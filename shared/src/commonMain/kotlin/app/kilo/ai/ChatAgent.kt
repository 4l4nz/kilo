package app.kilo.ai

import app.kilo.i18n.tr
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Runs one tool call; returns the JSON text sent back to the model as the tool result. */
fun interface ChatToolHandler {
    suspend fun handle(call: ToolCall): String
}

sealed interface AgentResult {
    data class Done(val text: String) : AgentResult
    data class Failed(val message: String, val needsSetup: Boolean) : AgentResult
}

/**
 * The tool-calling loop over the OpenAI-compatible chat API (PRD AI-01…AI-07):
 * ask the model, run any tool calls it makes, feed the results back, until it answers in text.
 */
class ChatAgent(private val client: OpenAiCompatibleClient) {

    suspend fun run(
        config: AiConfig,
        apiKey: String?,
        systemPrompt: String,
        history: List<JsonObject>,
        userContent: JsonElement,
        tools: JsonArray,
        handler: ChatToolHandler,
        maxSteps: Int = MAX_STEPS,
    ): AgentResult {
        val messages = mutableListOf<JsonElement>()
        messages += message("system", kotlinx.serialization.json.JsonPrimitive(systemPrompt))
        messages += history
        messages += message("user", userContent)
        var lastText: String? = null

        repeat(maxSteps) {
            val body = buildJsonObject {
                put("model", config.model)
                put("messages", JsonArray(messages))
                put("tools", tools)
            }
            val reply = try {
                client.complete(config, apiKey, body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return AgentResult.Failed(e.message ?: tr("网络错误", "Network error"), needsSetup = false)
            }
            if (!reply.ok) {
                return AgentResult.Failed(reply.describe(), needsSetup = reply.status == 401 || reply.status == 403 || reply.status == 404)
            }
            val text = reply.text()?.trim()?.takeIf { it.isNotEmpty() }
            val calls = reply.toolCalls()
            if (calls.isEmpty()) return AgentResult.Done(text ?: lastText.orEmpty())
            if (text != null) lastText = text
            messages += reply.assistantMessage() ?: return AgentResult.Done(text ?: lastText.orEmpty())
            for (call in calls) {
                val result = try {
                    handler.handle(call)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    """{"error":"${e.message?.replace("\"", "'") ?: "tool failed"}"}"""
                }
                messages += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", call.id)
                    put("content", result)
                }
            }
        }
        return AgentResult.Done(lastText.orEmpty())
    }

    companion object {
        const val MAX_STEPS = 5

        fun message(role: String, content: JsonElement): JsonObject = buildJsonObject {
            put("role", role)
            put("content", content)
        }
    }
}
