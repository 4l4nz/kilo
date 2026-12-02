package app.kilo.data

import app.kilo.data.db.AiActionEntity
import app.kilo.data.db.ChatDao
import app.kilo.data.db.ChatMessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Instant
import kotlinx.datetime.toInstant

/** Chat history and the records the AI proposed; confirming writes through the normal repositories. */
class ChatRepository(
    private val dao: ChatDao,
    private val diary: DiaryRepository,
    private val body: BodyRepository,
    private val training: AiTraining,
    private val clock: AppClock,
) {
    val messages: Flow<List<ChatMessage>> = dao.observeMessages().map { rows -> rows.map { it.toModel() } }
    val actions: Flow<List<AiAction>> = dao.observeActions().map { rows -> rows.mapNotNull { it.toModelOrNull() } }

    suspend fun addUser(text: String, imagePath: String?): Long = dao.insertMessage(
        ChatMessageEntity(role = ChatRole.USER.name, text = text, imagePath = imagePath, status = MessageStatus.DONE.name, createdAt = now()),
    )

    suspend fun startAssistant(): Long = dao.insertMessage(
        ChatMessageEntity(role = ChatRole.ASSISTANT.name, text = "", imagePath = null, status = MessageStatus.PENDING.name, createdAt = now()),
    )

    suspend fun finishAssistant(id: Long, text: String, error: Boolean) =
        dao.updateMessage(id, text, if (error) MessageStatus.ERROR.name else MessageStatus.DONE.name)

    /** Finished messages before [beforeId], oldest first, each with the records it proposed. */
    suspend fun history(beforeId: Long, limit: Int): List<Pair<ChatMessage, List<AiAction>>> =
        dao.recentDone(limit + 1)
            .filter { it.id < beforeId }
            .take(limit)
            .reversed()
            .map { row -> row.toModel() to dao.actionsFor(row.id).mapNotNull { it.toModelOrNull() } }

    suspend fun actionsFor(messageId: Long): List<AiAction> = dao.actionsFor(messageId).mapNotNull { it.toModelOrNull() }

    /** Stores a proposed record; with [autoConfirm] it is written straight away (PRD AI-04). */
    suspend fun propose(messageId: Long, payload: ActionPayload, autoConfirm: Boolean): AiAction {
        val t = now()
        val id = dao.insertAction(
            AiActionEntity(
                messageId = messageId,
                type = payload.type.name,
                payload = payload.encode(),
                status = ActionStatus.PENDING.name,
                recordRefs = null,
                createdAt = t,
                updatedAt = t,
            ),
        )
        if (autoConfirm) confirm(id)
        return dao.action(id)!!.toModelOrNull()!!
    }

    suspend fun confirm(actionId: Long): Boolean {
        val row = dao.action(actionId) ?: return false
        if (row.status != ActionStatus.PENDING.name) return false
        val refs = when (val p = decodePayload(ActionType.valueOf(row.type), row.payload)) {
            is ActionPayload.Food -> {
                if (p.value.items.isEmpty()) return false
                val ids = diary.addEntries(
                    epochDay = p.value.epochDay,
                    meal = Meal.parse(p.value.meal),
                    items = p.value.items.map { item ->
                        NewFoodEntry(item.name, item.grams.takeIf { it > 0 }, item.amountLabel, item.nutrition, item.confidence, item.foodId)
                    },
                    source = EntrySource.AI_CHAT,
                    photoPath = null,
                )
                "food:" + ids.joinToString(",")
            }
            is ActionPayload.Water -> "water:" + diary.addWater(p.value.ml, p.value.epochDay)
            is ActionPayload.Weight -> {
                // A past day keeps the time of day it was confirmed at.
                val at = p.value.epochDay?.let {
                    kotlinx.datetime.LocalDateTime(kotlinx.datetime.LocalDate.fromEpochDays(it), clock.localNow().time).toInstant(clock.zone)
                } ?: clock.now()
                "body:" + body.addManual(p.value.kg, p.value.bodyFatPct, at)
            }
            is ActionPayload.Workout -> "workout:" + training.recordWorkout(p.value)
            is ActionPayload.Plan -> training.createPlan(p.value).let { (id, prev) -> "program:$id,${prev ?: ""}" }
        }
        dao.updateAction(row.copy(status = ActionStatus.CONFIRMED.name, recordRefs = refs, updatedAt = now()))
        return true
    }

    /** Deletes the rows a confirmed record wrote. */
    suspend fun undo(actionId: Long) {
        val row = dao.action(actionId) ?: return
        if (row.status != ActionStatus.CONFIRMED.name) return
        val refs = row.recordRefs.orEmpty()
        val kind = refs.substringBefore(':', "")
        val ids = refs.substringAfter(':', "").split(',').map { it.trim().toLongOrNull() }
        if (kind == "program") {
            ids.firstOrNull()?.let { training.removePlan(it, ids.getOrNull(1)) }
        } else {
            ids.filterNotNull().forEach { id ->
                when (kind) {
                    "food" -> diary.deleteEntry(id)
                    "water" -> diary.deleteWater(id)
                    "body" -> body.delete(id)
                    "workout" -> training.deleteWorkout(id)
                }
            }
        }
        dao.updateAction(row.copy(status = ActionStatus.UNDONE.name, updatedAt = now()))
    }

    suspend fun cancel(actionId: Long) {
        val row = dao.action(actionId) ?: return
        if (row.status != ActionStatus.PENDING.name) return
        dao.updateAction(row.copy(status = ActionStatus.CANCELLED.name, updatedAt = now()))
    }

    /** Edits a pending food record (weights changed or items removed on the card). */
    suspend fun updateFood(actionId: Long, items: List<FoodItemPayload>, meal: Meal? = null) {
        val row = dao.action(actionId) ?: return
        if (row.status != ActionStatus.PENDING.name || row.type != ActionType.FOOD.name) return
        val current = payloadJson.decodeFromString(FoodPayload.serializer(), row.payload)
        val next = current.copy(items = items, meal = meal?.name ?: current.meal)
        dao.updateAction(row.copy(payload = ActionPayload.Food(next).encode(), updatedAt = now()))
    }

    suspend fun clear() {
        dao.clearActions()
        dao.clearMessages()
    }

    private fun now(): Long = clock.now().toEpochMilliseconds()

    private fun ChatMessageEntity.toModel() = ChatMessage(
        id = id,
        role = if (role == ChatRole.USER.name) ChatRole.USER else ChatRole.ASSISTANT,
        text = text,
        imagePath = imagePath,
        status = MessageStatus.entries.firstOrNull { it.name == status } ?: MessageStatus.DONE,
        createdAt = Instant.fromEpochMilliseconds(createdAt),
    )

    private fun AiActionEntity.toModelOrNull(): AiAction? {
        val type = ActionType.entries.firstOrNull { it.name == type } ?: return null
        val payload = runCatching { decodePayload(type, payload) }.getOrNull() ?: return null
        return AiAction(
            id = id,
            messageId = messageId,
            payload = payload,
            status = ActionStatus.entries.firstOrNull { it.name == status } ?: ActionStatus.PENDING,
            createdAt = Instant.fromEpochMilliseconds(createdAt),
        )
    }
}
