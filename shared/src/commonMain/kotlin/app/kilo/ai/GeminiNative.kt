package app.kilo.ai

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
 * Google's native Gemini API (generateContent), spoken through the same Chat Completions shapes the
 * rest of Kilo builds: [request] turns a chat-completions body into a generateContent body, and
 * [reply] turns the answer back into a chat-completions reply. Callers don't change.
 *
 * Function calls keep the model's thought signature in `tool_calls[].extra_content.google`, the
 * same place Google's OpenAI-compatible endpoint puts it, so it goes back to the model with the
 * tool results as Gemini 3 and 4 require.
 */
object GeminiNative {
    const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"

    /** Gemini doesn't always number its function calls; ids Kilo invents start with this and aren't sent back. */
    private const val MADE_UP_ID = "gemini-call-"

    fun url(baseUrl: String, model: String): String {
        val base = baseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_BASE_URL }
        return "$base/models/${model.trim().removePrefix("models/")}:generateContent"
    }

    /**
     * Gemini 3 and 4 think at "high" by default (Hydrogen, Neon), which makes a photo take tens of
     * seconds; "low" answers much sooner and is what these short logging tasks need. Older models
     * keep their own defaults.
     */
    fun thinkingLevel(model: String): String? =
        if (Regex("^gemini-[34]").containsMatchIn(model.trim().removePrefix("models/"))) "low" else null

    fun request(chat: JsonObject): JsonObject {
        val model = chat.string("model").orEmpty()
        val system = mutableListOf<String>()
        val contents = mutableListOf<Pair<String, MutableList<JsonObject>>>()
        val callNames = mutableMapOf<String, String>()

        fun add(role: String, parts: List<JsonObject>) {
            if (parts.isEmpty()) return
            val last = contents.lastOrNull()
            if (last != null && last.first == role) last.second += parts else contents += role to parts.toMutableList()
        }

        (chat["messages"] as? JsonArray).orEmpty().forEach { element ->
            val message = element as? JsonObject ?: return@forEach
            when (message.string("role")) {
                "system" -> textOf(message["content"])?.let(system::add)
                "user" -> add("user", userParts(message["content"]))
                "assistant" -> add("model", modelParts(message, callNames))
                "tool" -> add("user", listOf(functionResponse(message, callNames)))
            }
        }

        return buildJsonObject {
            if (system.isNotEmpty()) {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { addJsonObject { put("text", system.joinToString("\n\n")) } }
                }
            }
            put("contents", JsonArray(contents.map { (role, parts) -> buildJsonObject { put("role", role); put("parts", JsonArray(parts)) } }))
            val declarations = (chat["tools"] as? JsonArray).orEmpty().mapNotNull { tool ->
                val function = (tool as? JsonObject)?.get("function") as? JsonObject ?: return@mapNotNull null
                buildJsonObject {
                    put("name", function.string("name").orEmpty())
                    put("description", function.string("description").orEmpty())
                    function["parameters"]?.let { put("parametersJsonSchema", it) }
                }
            }
            if (declarations.isNotEmpty()) {
                putJsonArray("tools") { addJsonObject { put("functionDeclarations", JsonArray(declarations)) } }
            }
            thinkingLevel(model)?.let { level ->
                putJsonObject("generationConfig") { putJsonObject("thinkingConfig") { put("thinkingLevel", level) } }
            }
        }
    }

    /** A generateContent answer as a chat-completions reply; anything unreadable is returned as is. */
    fun reply(native: String): String {
        val root = runCatching { Json.parseToJsonElement(native).jsonObject }.getOrNull() ?: return native
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
        val parts = ((candidate?.get("content") as? JsonObject)?.get("parts") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val text = parts
            .filter { (it["thought"] as? JsonPrimitive)?.contentOrNull != "true" }
            .mapNotNull { it.string("text") }
            .joinToString("")
        val calls = parts.mapIndexedNotNull { index, part ->
            val call = part["functionCall"] as? JsonObject ?: return@mapIndexedNotNull null
            buildJsonObject {
                put("id", call.string("id") ?: "$MADE_UP_ID$index")
                put("type", "function")
                putJsonObject("function") {
                    put("name", call.string("name").orEmpty())
                    put("arguments", (call["args"] as? JsonObject ?: JsonObject(emptyMap())).toString())
                }
                part.string("thoughtSignature")?.let { signature ->
                    putJsonObject("extra_content") { putJsonObject("google") { put("thought_signature", signature) } }
                }
            }
        }
        return buildJsonObject {
            putJsonArray("choices") {
                addJsonObject {
                    put("index", 0)
                    putJsonObject("message") {
                        put("role", "assistant")
                        put("content", if (text.isEmpty()) JsonNull else JsonPrimitive(text))
                        if (calls.isNotEmpty()) put("tool_calls", JsonArray(calls))
                    }
                    put("finish_reason", if (calls.isNotEmpty()) "tool_calls" else candidate?.string("finishReason")?.lowercase() ?: "stop")
                }
            }
        }.toString()
    }

    private fun userParts(content: JsonElement?): List<JsonObject> = when (content) {
        is JsonPrimitive -> listOfNotNull(content.contentOrNull?.takeIf { it.isNotBlank() }?.let { text(it) })
        is JsonArray -> content.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            when (o.string("type")) {
                "text" -> o.string("text")?.takeIf { it.isNotBlank() }?.let { text(it) }
                "image_url" -> ((o["image_url"] as? JsonObject)?.string("url") ?: o.string("image_url"))?.let(::inlineImage)
                else -> null
            }
        }
        else -> emptyList()
    }

    /** Kilo only sends photos as data URLs: data:image/jpeg;base64,…. */
    private fun inlineImage(url: String): JsonObject? {
        val match = Regex("^data:([^;,]+);base64,(.+)$", RegexOption.DOT_MATCHES_ALL).find(url) ?: return null
        return buildJsonObject {
            putJsonObject("inlineData") {
                put("mimeType", match.groupValues[1])
                put("data", match.groupValues[2])
            }
        }
    }

    private fun modelParts(message: JsonObject, callNames: MutableMap<String, String>): List<JsonObject> {
        val parts = mutableListOf<JsonObject>()
        textOf(message["content"])?.let { parts += text(it) }
        (message["tool_calls"] as? JsonArray).orEmpty().forEach { element ->
            val call = element as? JsonObject ?: return@forEach
            val function = call["function"] as? JsonObject ?: return@forEach
            val name = function.string("name") ?: return@forEach
            val id = call.string("id")
            if (id != null) callNames[id] = name
            val args = when (val raw = function["arguments"]) {
                is JsonPrimitive -> raw.contentOrNull?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                is JsonObject -> raw
                else -> null
            } ?: JsonObject(emptyMap())
            val signature = ((call["extra_content"] as? JsonObject)?.get("google") as? JsonObject)?.string("thought_signature")
            parts += buildJsonObject {
                putJsonObject("functionCall") {
                    if (id != null && !id.startsWith(MADE_UP_ID)) put("id", id)
                    put("name", name)
                    put("args", args)
                }
                if (signature != null) put("thoughtSignature", signature)
            }
        }
        return parts
    }

    private fun functionResponse(message: JsonObject, callNames: Map<String, String>): JsonObject {
        val id = message.string("tool_call_id")
        val raw = textOf(message["content"]).orEmpty()
        val parsed = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
        // The API wants an object; anything else is wrapped.
        val response = parsed as? JsonObject ?: buildJsonObject { put("result", parsed ?: JsonPrimitive(raw)) }
        return buildJsonObject {
            putJsonObject("functionResponse") {
                if (id != null && !id.startsWith(MADE_UP_ID)) put("id", id)
                put("name", id?.let(callNames::get) ?: "tool")
                put("response", response)
            }
        }
    }

    private fun text(value: String): JsonObject = buildJsonObject { put("text", value) }

    private fun textOf(content: JsonElement?): String? = when (content) {
        is JsonPrimitive -> content.contentOrNull
        is JsonArray -> content.mapNotNull { (it as? JsonObject)?.takeIf { o -> o.string("type") == "text" }?.string("text") }.joinToString("\n")
        else -> null
    }?.takeIf { it.isNotBlank() }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
