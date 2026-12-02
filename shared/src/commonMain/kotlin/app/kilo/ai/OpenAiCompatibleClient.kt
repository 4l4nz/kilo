package app.kilo.ai

import app.kilo.i18n.tr
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

fun createHttpClient(engine: HttpClientEngine): HttpClient = HttpClient(engine) {
    expectSuccess = false
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(HttpTimeout) {
        // A photo plus model thinking can take well over 10 s before the first byte comes back.
        // Without socketTimeoutMillis OkHttp keeps its 10 s read timeout and the request fails.
        requestTimeoutMillis = 120_000
        socketTimeoutMillis = 90_000
        connectTimeoutMillis = 15_000
    }
}

/**
 * Speaks the OpenAI Chat Completions dialect that OpenRouter, Qwen, Doubao, Ollama and others share.
 * With [AiProvider.GOOGLE] and [AiProvider.ANTHROPIC] the same bodies go to Gemini's native
 * generateContent API or Anthropic's Messages API instead, translated both ways by [GeminiNative] and
 * [AnthropicNative], so callers build one request shape for every provider.
 */
class OpenAiCompatibleClient(private val http: HttpClient) {

    suspend fun testConnection(config: AiConfig, apiKey: String?): ConnectionReport {
        val toolCall = try {
            send(config, apiKey, toolProbe(config.model))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ConnectionReport(CheckResult.Fail(e.message ?: e::class.simpleName.orEmpty()), CheckResult.Skipped, CheckResult.Skipped)
        }
        if (!toolCall.ok) {
            return ConnectionReport(CheckResult.Fail(toolCall.describe()), CheckResult.Skipped, CheckResult.Skipped)
        }
        val tools = if (toolCall.calledTool(PROBE_TOOL)) CheckResult.Pass else CheckResult.Fail(tr("模型没有调用工具", "The model didn't call the tool"))

        val vision = try {
            val reply = send(config, apiKey, visionProbe(config.model))
            when {
                !reply.ok -> CheckResult.Fail(reply.describe())
                reply.text().isNullOrBlank() -> CheckResult.Fail(tr("模型没有返回内容", "The model returned nothing"))
                else -> CheckResult.Pass
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CheckResult.Fail(e.message ?: e::class.simpleName.orEmpty())
        }
        return ConnectionReport(CheckResult.Pass, tools, vision)
    }

    /** One chat-completions round trip; [body] must already carry the model and messages. */
    suspend fun complete(config: AiConfig, apiKey: String?, body: JsonObject): Reply = send(config, apiKey, body)

    private suspend fun send(config: AiConfig, apiKey: String?, body: JsonObject): Reply = when (config.provider) {
        AiProvider.GOOGLE -> {
            val response = http.post(GeminiNative.url(config.baseUrl, config.model)) {
                contentType(ContentType.Application.Json)
                if (!apiKey.isNullOrBlank()) header("x-goog-api-key", apiKey)
                setBody(GeminiNative.request(body))
            }
            val raw = response.bodyAsText()
            val ok = response.status.isSuccess()
            // Errors keep Google's own body: {"error":{"message":…}} reads the same as OpenAI's.
            Reply(response.status.value, ok, if (ok) GeminiNative.reply(raw) else raw)
        }
        AiProvider.ANTHROPIC -> {
            val response = http.post(AnthropicNative.url(config.baseUrl)) {
                contentType(ContentType.Application.Json)
                if (!apiKey.isNullOrBlank()) header("x-api-key", apiKey)
                AnthropicNative.headers(config.model, config.baseUrl).forEach { (name, value) -> header(name, value) }
                setBody(AnthropicNative.request(body, config.baseUrl))
            }
            val raw = response.bodyAsText()
            val ok = response.status.isSuccess()
            // Anthropic errors carry {"error":{"message":…}} too, so describe() reads them as is.
            Reply(response.status.value, ok, if (ok) AnthropicNative.reply(raw) else raw)
        }
        AiProvider.OPENAI_COMPATIBLE -> post(chatUrl(config.baseUrl), apiKey, body)
    }

    private suspend fun post(url: String, apiKey: String?, body: JsonObject): Reply {
        val response = http.post(url) {
            contentType(ContentType.Application.Json)
            if (!apiKey.isNullOrBlank()) bearerAuth(apiKey)
            setBody(body)
        }
        return Reply(response.status.value, response.status.isSuccess(), response.bodyAsText())
    }

    class Reply(val status: Int, val ok: Boolean, val raw: String) {
        private val message: JsonObject? by lazy {
            runCatching {
                Json.parseToJsonElement(raw).jsonObject["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject
            }.getOrNull()
        }

        fun calledTool(name: String): Boolean = toolArguments(name) != null

        /** Every tool call in the reply, in order. */
        fun toolCalls(): List<ToolCall> {
            val calls = message?.get("tool_calls") as? JsonArray ?: return emptyList()
            return calls.mapIndexedNotNull { index, call ->
                runCatching {
                    val o = call.jsonObject
                    val function = o["function"]!!.jsonObject
                    val args = function["arguments"]
                    ToolCall(
                        id = (o["id"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: "call_$index",
                        name = function["name"]!!.jsonPrimitive.content,
                        arguments = (args as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: args?.toString() ?: "{}",
                    )
                }.getOrNull()
            }
        }

        /**
         * The assistant message to send back with the tool results. Provider extras inside tool_calls are kept
         * (Gemini's thought signatures live there), as are DeepSeek's reasoning_content and the message-level extra_content
         * that holds Claude's original blocks; other top-level keys are dropped.
         */
        fun assistantMessage(): JsonObject? {
            val m = message ?: return null
            return JsonObject(
                buildMap {
                    put("role", kotlinx.serialization.json.JsonPrimitive("assistant"))
                    put("content", m["content"] ?: kotlinx.serialization.json.JsonNull)
                    m["tool_calls"]?.let { put("tool_calls", it) }
                    m["reasoning_content"]?.let { put("reasoning_content", it) }
                    m["extra_content"]?.let { put("extra_content", it) }
                },
            )
        }

        /** The JSON arguments string of the first call to [name], if the model made one. */
        fun toolArguments(name: String): String? {
            val calls = message?.get("tool_calls") as? JsonArray ?: return null
            return calls.firstNotNullOfOrNull { call ->
                runCatching {
                    val function = call.jsonObject["function"]!!.jsonObject
                    if (function["name"]!!.jsonPrimitive.content == name) function["arguments"]?.jsonPrimitive?.contentOrNull ?: "{}" else null
                }.getOrNull()
            }
        }

        fun text(): String? = runCatching { message?.get("content")?.jsonPrimitive?.contentOrNull }.getOrNull()

        fun describe(): String {
            val apiMessage = runCatching {
                Json.parseToJsonElement(raw).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
            }.getOrNull()
            return "HTTP $status" + (apiMessage ?: raw.take(160)).let { if (it.isBlank()) "" else " · $it" }
        }
    }

    companion object {
        const val PROBE_TOOL = "record_ping"

        fun chatUrl(baseUrl: String): String {
            val base = baseUrl.trim().trimEnd('/')
            return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        }

        internal fun toolProbe(model: String): JsonObject = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    put("content", "调用 $PROBE_TOOL 工具,参数 value 为 42。不要回复其他内容。") // i18n: zh only
                }
            }
            putJsonArray("tools") {
                addJsonObject {
                    put("type", "function")
                    putJsonObject("function") {
                        put("name", PROBE_TOOL)
                        put("description", "Records a number for a connection test.")
                        putJsonObject("parameters") {
                            put("type", "object")
                            putJsonObject("properties") {
                                putJsonObject("value") { put("type", "integer") }
                            }
                            putJsonArray("required") { add("value") }
                        }
                    }
                }
            }
        }

        internal fun visionProbe(model: String): JsonObject = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", "这张图片是什么颜色?只回答颜色。") // i18n: zh only
                        }
                        addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/png;base64,$RED_SQUARE_PNG") }
                        }
                    }
                }
            }
        }

        /** 32×32 solid red PNG. */
        private const val RED_SQUARE_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAIAAAD8GO2jAAAAKklEQVR42mN4amlKU8QwasGoBaMWjFowasGoBaMWjFowasGoBaMWDBULAG4PTEzizTiCAAAAAElFTkSuQmCC"
    }
}
