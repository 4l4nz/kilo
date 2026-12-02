package app.kilo.ui.chat

import app.kilo.i18n.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.ai.AgentResult
import app.kilo.ai.AiConfig
import app.kilo.ai.ChatAgent
import app.kilo.ai.ChatContext
import app.kilo.ai.ChatTools
import app.kilo.ai.ConfirmPolicy
import app.kilo.data.ActionPayload
import app.kilo.data.ActionStatus
import app.kilo.data.AiAction
import app.kilo.data.ChatMessage
import app.kilo.data.ChatRepository
import app.kilo.data.ChatRole
import app.kilo.data.FoodItemPayload
import app.kilo.data.Meal
import app.kilo.data.PhotoStore
import app.kilo.data.SettingsRepository
import app.kilo.data.nutrition
import app.kilo.domain.NumberText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.roundToInt

data class ChatItem(val message: ChatMessage, val actions: List<AiAction>)

data class ChatUiState(
    val items: List<ChatItem> = emptyList(),
    val config: AiConfig = AiConfig(),
    val sending: Boolean = false,
    val attachment: ByteArray? = null,
)

class ChatViewModel(
    private val chat: ChatRepository,
    private val agent: ChatAgent,
    private val tools: ChatTools,
    private val context: ChatContext,
    private val settings: SettingsRepository,
    private val photos: PhotoStore,
) : ViewModel() {
    private val sending = MutableStateFlow(false)
    private val attachment = MutableStateFlow<ByteArray?>(null)

    val state: StateFlow<ChatUiState> = combine(chat.messages, chat.actions, settings.aiConfig, sending, attachment) { messages, actions, config, busy, photo ->
        val byMessage = actions.groupBy { it.messageId }
        ChatUiState(
            items = messages.map { ChatItem(it, byMessage[it.id].orEmpty()) },
            config = config,
            sending = busy,
            attachment = photo,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    fun attach(jpeg: ByteArray?) {
        attachment.value = jpeg
    }

    fun send(text: String) {
        val message = text.trim()
        val photo = attachment.value
        if (sending.value || (message.isEmpty() && photo == null)) return
        attachment.value = null
        sending.value = true
        viewModelScope.launch {
            try {
                val config = settings.aiConfig.first()
                val imagePath = photo?.takeIf { settings.savePhotos.first() }?.let { photos.save(it) }
                val userId = chat.addUser(message, imagePath)
                val history = buildHistory(userId)
                val assistantId = chat.startAssistant()
                if (!config.isComplete) {
                    chat.finishAssistant(assistantId, tr("还没有设置模型，先到「我的 → AI 设置」填好 Base URL、模型和 API Key。", "No model is set up yet. Go to Me → AI settings and fill in the base URL, model and API key."), error = true)
                    return@launch
                }
                val result = agent.run(
                    config = config,
                    apiKey = settings.apiKey(),
                    systemPrompt = context.systemPrompt(),
                    history = history,
                    userContent = userContent(message, photo),
                    tools = ChatTools.definitions,
                    handler = tools.handler(assistantId, autoConfirm = config.confirmPolicy == ConfirmPolicy.AUTO_HIGH_CONFIDENCE),
                )
                when (result) {
                    is AgentResult.Done -> {
                        val text = result.text.ifBlank {
                            if (chat.actionsFor(assistantId).isNotEmpty()) tr("请确认下面的记录。", "Please confirm the entries below.") else tr("好的。", "OK.")
                        }
                        chat.finishAssistant(assistantId, text, error = false)
                    }
                    is AgentResult.Failed -> chat.finishAssistant(
                        assistantId,
                        // The provider's message may already end in a full stop.
                        if (result.needsSetup) tr("模型连接失败：${result.message.trimEnd('.', '。', ' ')}。请检查 AI 设置。", "Couldn't reach the model: ${result.message.trimEnd('.', '。', ' ')}. Check the AI settings.") else tr("出错了：${result.message}", "Something went wrong: ${result.message}"),
                        error = true,
                    )
                }
            } finally {
                sending.value = false
            }
        }
    }

    fun confirm(action: AiAction) = launchIo { chat.confirm(action.id) }
    fun undo(action: AiAction) = launchIo { chat.undo(action.id) }
    fun cancel(action: AiAction) = launchIo { chat.cancel(action.id) }
    fun clearChat() = launchIo { chat.clear() }

    fun setFoodGrams(action: AiAction, index: Int, grams: Double) {
        val food = (action.payload as? ActionPayload.Food)?.value ?: return
        val items = food.items.mapIndexed { i, item -> if (i == index) item.withGrams(grams) else item }
        launchIo { chat.updateFood(action.id, items) }
    }

    fun removeFoodItem(action: AiAction, index: Int) {
        val food = (action.payload as? ActionPayload.Food)?.value ?: return
        val items = food.items.filterIndexed { i, _ -> i != index }
        launchIo { if (items.isEmpty()) chat.cancel(action.id) else chat.updateFood(action.id, items) }
    }

    fun setFoodMeal(action: AiAction, meal: Meal) {
        val food = (action.payload as? ActionPayload.Food)?.value ?: return
        launchIo { chat.updateFood(action.id, food.items, meal) }
    }

    private fun launchIo(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    /** Recent finished turns as plain text; records are summarised so the model knows what was logged. */
    private suspend fun buildHistory(beforeId: Long): List<JsonObject> {
        val turns = chat.history(beforeId, HISTORY_MESSAGES)
            .dropWhile { (m, _) -> m.role != ChatRole.USER }
        return turns.map { (m, actions) ->
            val text = buildString {
                append(m.text)
                if (m.role == ChatRole.USER && m.imagePath != null) append(tr(" [附了一张照片]", " [attached a photo]"))
                actions.forEach { action ->
                    append(tr("\n[记录卡片] ", "\n[Entry card] ")).append(summary(action)).append(",")
                    append(
                        when (action.status) {
                            ActionStatus.CONFIRMED -> tr("已记录，已计入今日数据", "logged, counted in today's numbers")
                            ActionStatus.PENDING -> tr("待用户确认，尚未计入", "waiting for the user to confirm, not counted yet")
                            ActionStatus.UNDONE -> tr("已撤销，不计入", "undone, not counted")
                            ActionStatus.CANCELLED -> tr("已取消，不计入", "cancelled, not counted")
                        },
                    )
                }
            }
            ChatAgent.message(if (m.role == ChatRole.USER) "user" else "assistant", JsonPrimitive(text.trim()))
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun userContent(text: String, photo: ByteArray?): JsonElement {
        if (photo == null) return JsonPrimitive(text)
        return buildJsonArray {
            addJsonObject {
                put("type", "text")
                put("text", text.ifBlank { tr("这是我这一餐的照片，帮我记录。", "Here's a photo of my meal, please log it.") })
            }
            addJsonObject {
                put("type", "image_url")
                putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.Default.encode(photo)) }
            }
        }
    }

    private fun FoodItemPayload.withGrams(value: Double): FoodItemPayload {
        val g = value.coerceIn(1.0, 3000.0)
        return if (g.roundToInt() == grams.roundToInt()) this else copy(grams = g, amountLabel = null, confidence = null)
    }

    companion object {
        private const val HISTORY_MESSAGES = 12

        fun summary(action: AiAction): String = when (val p = action.payload) {
            is ActionPayload.Food -> tr("${Meal.parse(p.value.meal).label} ${p.value.items.size} 项 ${p.value.items.sumOf { it.nutrition.kcal }.roundToInt()} 千卡", "${Meal.parse(p.value.meal).label} ${p.value.items.size} ${if (p.value.items.size == 1) "item" else "items"} ${p.value.items.sumOf { it.nutrition.kcal }.roundToInt()} kcal")
            is ActionPayload.Water -> tr("饮水 ${p.value.ml} ml", "Water ${p.value.ml} ml")
            is ActionPayload.Weight -> tr("体重 ${NumberText.oneDecimal(p.value.kg)} kg", "Weight ${NumberText.oneDecimal(p.value.kg)} kg")
            is ActionPayload.Workout -> tr("训练 ${p.value.exercises.size} 个动作 ${p.value.exercises.sumOf { it.sets.size }} 组", "Workout: ${p.value.exercises.size} exercises, ${p.value.exercises.sumOf { it.sets.size }} sets")
            is ActionPayload.Plan -> tr("计划「${p.value.name}」${p.value.routines.size} 个训练日", "Plan “${p.value.name}”: ${p.value.routines.size} training days")
        }
    }
}
