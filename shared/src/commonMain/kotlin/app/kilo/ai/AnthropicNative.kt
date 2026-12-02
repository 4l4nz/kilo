package app.kilo.ai

import app.kilo.i18n.tr
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Anthropic's Messages API (POST /v1/messages), spoken through the chat-completions shapes the rest
 * of Kilo builds: [request] turns a chat-completions body into a Messages body and [reply] turns
 * the answer back. Raw HTTP because this is Kotlin Multiplatform common code, where Anthropic's
 * Java SDK can't run.
 *
 * Each assistant turn keeps Claude's own content blocks in `extra_content.anthropic.content` and
 * they go back unchanged with the tool results: thinking blocks must be replayed exactly as they
 * came, and a fallback block must stay where it appeared.
 */
object AnthropicNative {
    const val DEFAULT_BASE_URL = "https://api.anthropic.com"
    const val API_VERSION = "2026-10-21"
    const val DEFAULT_MODEL = "claude-opus-5-5"
    private const val MAX_TOKENS = 16_000
    private const val FALLBACK_BETA = "server-side-fallback-2026-07-01"

    fun url(baseUrl: String): String {
        val base = baseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_BASE_URL }
        return when {
            base.endsWith("/v1/messages") -> base
            base.endsWith("/v1") -> "$base/messages"
            else -> "$base/v1/messages"
        }
    }

    /**
     * Kilo's calls are short logging and chat turns, which do well at low effort. Effort exists from
     * the 4.5 / 4.6 generation on; older models reject it, so they keep their defaults.
     */
    fun effort(model: String): String? =
        if (Regex("^claude-(fable|mythos|opus-5|opus-4-[5-8]|sonnet-5|sonnet-4-6|haiku-5)").containsMatchIn(model.trim())) "low" else null

    /**
     * When a safety classifier declines, the API re-runs the request on a fallback model it picks.
     * On by default for the models that take it, on Anthropic's own API only (proxies may not).
     */
    fun usesFallbacks(model: String, baseUrl: String): Boolean =
        Regex("^claude-(fable-5-2|fable-5-1|opus-5-5|opus-5|sonnet-5-5)$").matches(model.trim()) && url(baseUrl).startsWith(DEFAULT_BASE_URL)

    fun headers(model: String, baseUrl: String): Map<String, String> = buildMap {
        put("anthropic-version", API_VERSION)
        if (usesFallbacks(model, baseUrl)) put("anthropic-beta", FALLBACK_BETA)
    }

    fun request(chat: JsonObject, baseUrl: String = ""): JsonObject {
        val model = chat.string("model").orEmpty()
        val system = mutableListOf<String>()
        val messages = mutableListOf<Pair<String, MutableList<JsonObject>>>()

        fun add(role: String, blocks: List<JsonObject>) {
            if (blocks.isEmpty()) return
            val last = messages.lastOrNull()
            if (last != null && last.first == role) last.second += blocks else messages += role to blocks.toMutableList()
        }

        (chat["messages"] as? JsonArray).orEmpty().forEach { element ->
            val message = element as? JsonObject ?: return@forEach
            when (message.string("role")) {
                "system" -> textOf(message["content"])?.let(system::add)
                "user" -> add("user", userBlocks(message["content"]))
                "assistant" -> add("assistant", assistantBlocks(message))
                "tool" -> add("user", listOf(toolResult(message)))
            }
        }

        return buildJsonObject {
            put("model", model)
            put("max_tokens", MAX_TOKENS)
            if (system.isNotEmpty()) put("system", system.joinToString("\n\n"))
            put("messages", JsonArray(messages.map { (role, blocks) -> buildJsonObject { put("role", role); put("content", JsonArray(blocks)) } }))
            val tools = (chat["tools"] as? JsonArray).orEmpty().mapNotNull { tool ->
                val function = (tool as? JsonObject)?.get("function") as? JsonObject ?: return@mapNotNull null
                buildJsonObject {
                    put("name", function.string("name").orEmpty())
                    put("description", function.string("description").orEmpty())
                    put("input_schema", function["parameters"] ?: buildJsonObject { put("type", "object") })
                }
            }
            if (tools.isNotEmpty()) put("tools", JsonArray(tools))
            effort(model)?.let { level -> putJsonObject("output_config") { put("effort", level) } }
            if (usesFallbacks(model, baseUrl)) put("fallbacks", "default")
        }
    }

    /** A Messages answer as a chat-completions reply; anything unreadable is returned as is. */
    fun reply(native: String): String {
        val root = runCatching { Json.parseToJsonElement(native).jsonObject }.getOrNull() ?: return native
        val content = (root["content"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val stop = root.string("stop_reason")
        var text = content.filter { it.string("type") == "text" }.mapNotNull { it.string("text") }.joinToString("")
        // A refusal can cut a tool call off mid-input, and so can running out of tokens: never run those.
        val runnable = stop != "refusal" && stop != "max_tokens"
        val calls = if (!runnable) emptyList() else content.filter { it.string("type") == "tool_use" }.map { block ->
            buildJsonObject {
                put("id", block.string("id").orEmpty())
                put("type", "function")
                putJsonObject("function") {
                    put("name", block.string("name").orEmpty())
                    put("arguments", (block["input"] as? JsonObject ?: JsonObject(emptyMap())).toString())
                }
            }
        }
        if (stop == "refusal" && text.isBlank()) text = tr("模型拒绝了这个请求。", "The model declined this request.")
        return buildJsonObject {
            putJsonArray("choices") {
                addJsonObject {
                    put("index", 0)
                    putJsonObject("message") {
                        put("role", "assistant")
                        put("content", if (text.isEmpty()) JsonNull else JsonPrimitive(text))
                        if (calls.isNotEmpty()) {
                            put("tool_calls", JsonArray(calls))
                            putJsonObject("extra_content") { putJsonObject("anthropic") { put("content", JsonArray(content)) } }
                        }
                    }
                    put("finish_reason", if (calls.isNotEmpty()) "tool_calls" else stop ?: "stop")
                }
            }
        }.toString()
    }

    private fun userBlocks(content: JsonElement?): List<JsonObject> = when (content) {
        is JsonPrimitive -> listOfNotNull(content.contentOrNull?.takeIf { it.isNotBlank() }?.let { text(it) })
        is JsonArray -> content.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            when (o.string("type")) {
                "text" -> o.string("text")?.takeIf { it.isNotBlank() }?.let { text(it) }
                "image_url" -> ((o["image_url"] as? JsonObject)?.string("url") ?: o.string("image_url"))?.let(::image)
                else -> null
            }
        }
        else -> emptyList()
    }

    private fun image(url: String): JsonObject {
        val data = Regex("^data:([^;,]+);base64,(.+)$", RegexOption.DOT_MATCHES_ALL).find(url)
        return buildJsonObject {
            put("type", "image")
            putJsonObject("source") {
                if (data != null) {
                    put("type", "base64")
                    put("media_type", data.groupValues[1])
                    put("data", data.groupValues[2])
                } else {
                    put("type", "url")
                    put("url", url)
                }
            }
        }
    }

    private fun assistantBlocks(message: JsonObject): List<JsonObject> {
        // Claude's own blocks, as it sent them, when this turn came from Claude.
        val original = ((message["extra_content"] as? JsonObject)?.get("anthropic") as? JsonObject)?.get("content") as? JsonArray
        if (original != null) return original.mapNotNull { it as? JsonObject }
        val blocks = mutableListOf<JsonObject>()
        textOf(message["content"])?.let { blocks += text(it) }
        (message["tool_calls"] as? JsonArray).orEmpty().forEach { element ->
            val call = element as? JsonObject ?: return@forEach
            val function = call["function"] as? JsonObject ?: return@forEach
            val input = when (val raw = function["arguments"]) {
                is JsonPrimitive -> raw.contentOrNull?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                is JsonObject -> raw
                else -> null
            } ?: JsonObject(emptyMap())
            blocks += buildJsonObject {
                put("type", "tool_use")
                put("id", call.string("id").orEmpty())
                put("name", function.string("name").orEmpty())
                put("input", input)
            }
        }
        return blocks
    }

    private fun toolResult(message: JsonObject): JsonObject {
        val raw = textOf(message["content"]).orEmpty()
        // Kilo reports a failed tool as {"error": …}; Claude reads is_error to recover from it.
        val failed = runCatching { (Json.parseToJsonElement(raw) as? JsonObject)?.containsKey("error") == true }.getOrDefault(false)
        return buildJsonObject {
            put("type", "tool_result")
            put("tool_use_id", message.string("tool_call_id").orEmpty())
            put("content", raw)
            if (failed) put("is_error", true)
        }
    }

    private fun text(value: String): JsonObject = buildJsonObject { put("type", "text"); put("text", value) }

    private fun textOf(content: JsonElement?): String? = when (content) {
        is JsonPrimitive -> content.contentOrNull
        is JsonArray -> content.mapNotNull { (it as? JsonObject)?.takeIf { o -> o.string("type") == "text" }?.string("text") }.joinToString("\n")
        else -> null
    }?.takeIf { it.isNotBlank() }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
