package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.domain.DraftItem
import app.kilo.domain.DraftOrigin
import app.kilo.domain.Nutrition
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ChatRole { USER, ASSISTANT }

enum class MessageStatus { PENDING, DONE, ERROR }

data class ChatMessage(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val imagePath: String?,
    val status: MessageStatus,
    val createdAt: Instant,
)

enum class ActionType { FOOD, WATER, WEIGHT, WORKOUT, PLAN }

enum class ActionStatus(val label: String) {
    PENDING(tr("待确认", "Pending")),
    CONFIRMED(tr("已记录", "Logged")),
    UNDONE(tr("已撤销", "Undone")),
    CANCELLED(tr("已取消", "Cancelled")),
}

/** One food inside a proposed record; nutrition is measured at [baseGrams] like [DraftItem]. */
@Serializable
data class FoodItemPayload(
    val name: String,
    val amountLabel: String? = null,
    val grams: Double,
    val baseGrams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val confidence: Double? = null,
    val foodId: Long? = null,
    val fromLibrary: Boolean = false,
    val liquid: Boolean = false,
    val image: String? = null,
)

@Serializable
data class FoodPayload(val meal: String, val epochDay: Int, val items: List<FoodItemPayload>)

@Serializable
data class WaterPayload(val ml: Int, val epochDay: Int)

@Serializable
data class WeightPayload(
    val kg: Double,
    val bodyFatPct: Double? = null,
    /** A past day the user named ("昨天 82.4"); null is now. */
    val epochDay: Int? = null,
)

/** One set the user told the AI about: load × reps, a hold, or minutes of cardio. */
@Serializable
data class WorkoutSetPayload(val kg: Double? = null, val reps: Int? = null, val sec: Int? = null, val minutes: Double? = null)

@Serializable
data class WorkoutExercisePayload(val name: String, val exerciseId: String? = null, val sets: List<WorkoutSetPayload>)

/** A finished workout to log from the chat. */
@Serializable
data class WorkoutPayload(
    val name: String,
    val epochDay: Int,
    /** Minutes after midnight the session started; null for 18:00. */
    val startMinute: Int? = null,
    val minutes: Int,
    val exercises: List<WorkoutExercisePayload>,
)

@Serializable
data class PlanExercisePayload(
    val name: String,
    val exerciseId: String? = null,
    val sets: Int,
    val repsMin: Int? = null,
    val repsMax: Int? = null,
    val sec: Int? = null,
    val restSec: Int = 0,
    val weightKg: Double? = null,
)

@Serializable
data class PlanRoutinePayload(val name: String, val focus: String = "", val exercises: List<PlanExercisePayload>)

/** A training plan the AI drafted toward a goal (PRD WO-05). */
@Serializable
data class PlanPayload(
    val name: String,
    /** WEEK or ROTATION. */
    val mode: String,
    val perWeek: Int,
    val routines: List<PlanRoutinePayload>,
    /** Week mode: ISO weekday (1 = Monday) → routine index. */
    val days: Map<Int, Int> = emptyMap(),
    /** The progression rule the routines follow. */
    val progression: String = "DOUBLE",
)

sealed interface ActionPayload {
    data class Food(val value: FoodPayload) : ActionPayload
    data class Water(val value: WaterPayload) : ActionPayload
    data class Weight(val value: WeightPayload) : ActionPayload
    data class Workout(val value: WorkoutPayload) : ActionPayload
    data class Plan(val value: PlanPayload) : ActionPayload

    val type: ActionType
        get() = when (this) {
            is Food -> ActionType.FOOD
            is Water -> ActionType.WATER
            is Weight -> ActionType.WEIGHT
            is Workout -> ActionType.WORKOUT
            is Plan -> ActionType.PLAN
        }
}

data class AiAction(
    val id: Long,
    val messageId: Long,
    val payload: ActionPayload,
    val status: ActionStatus,
    val createdAt: Instant,
)

internal val payloadJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

internal fun ActionPayload.encode(): String = when (this) {
    is ActionPayload.Food -> payloadJson.encodeToString(FoodPayload.serializer(), value)
    is ActionPayload.Water -> payloadJson.encodeToString(WaterPayload.serializer(), value)
    is ActionPayload.Weight -> payloadJson.encodeToString(WeightPayload.serializer(), value)
    is ActionPayload.Workout -> payloadJson.encodeToString(WorkoutPayload.serializer(), value)
    is ActionPayload.Plan -> payloadJson.encodeToString(PlanPayload.serializer(), value)
}

internal fun decodePayload(type: ActionType, json: String): ActionPayload = when (type) {
    ActionType.FOOD -> ActionPayload.Food(payloadJson.decodeFromString(FoodPayload.serializer(), json))
    ActionType.WATER -> ActionPayload.Water(payloadJson.decodeFromString(WaterPayload.serializer(), json))
    ActionType.WEIGHT -> ActionPayload.Weight(payloadJson.decodeFromString(WeightPayload.serializer(), json))
    ActionType.WORKOUT -> ActionPayload.Workout(payloadJson.decodeFromString(WorkoutPayload.serializer(), json))
    ActionType.PLAN -> ActionPayload.Plan(payloadJson.decodeFromString(PlanPayload.serializer(), json))
}

fun FoodItemPayload.toDraft(key: Int): DraftItem = DraftItem(
    key = key,
    name = name,
    amountLabel = amountLabel,
    grams = grams,
    baseGrams = baseGrams,
    base = Nutrition(kcal, proteinG, carbsG, fatG),
    confidence = confidence,
    origin = if (fromLibrary) DraftOrigin.LIBRARY else DraftOrigin.ESTIMATE,
    foodId = foodId,
    liquid = liquid,
    image = image,
)

fun DraftItem.toPayload(): FoodItemPayload = FoodItemPayload(
    name = name,
    amountLabel = amountLabel,
    grams = grams,
    baseGrams = baseGrams,
    kcal = base.kcal,
    proteinG = base.proteinG,
    carbsG = base.carbsG,
    fatG = base.fatG,
    confidence = confidence,
    foodId = foodId,
    fromLibrary = origin == DraftOrigin.LIBRARY,
    liquid = liquid,
    image = image,
)

/** Nutrition of the item at its current weight. */
val FoodItemPayload.nutrition: Nutrition get() = toDraft(0).nutrition
