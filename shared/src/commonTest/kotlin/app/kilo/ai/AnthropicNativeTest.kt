package app.kilo.ai

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnthropicNativeTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun urlAcceptsHostOrVersionedBase() {
        assertEquals("https://api.anthropic.com/v1/messages", AnthropicNative.url(""))
        assertEquals("https://proxy.test/v1/messages", AnthropicNative.url("https://proxy.test/v1/"))
        assertEquals("https://proxy.test/v1/messages", AnthropicNative.url("https://proxy.test"))
    }

    @Test
    fun effortOnlyWhereTheModelTakesIt() {
        assertEquals("low", AnthropicNative.effort("claude-opus-5-5"))
        assertEquals("low", AnthropicNative.effort("claude-haiku-5-5"))
        assertEquals("low", AnthropicNative.effort("claude-sonnet-4-6"))
        assertNull(AnthropicNative.effort("claude-haiku-4-5"))
        assertNull(AnthropicNative.effort("claude-sonnet-4-5"))
    }

    @Test
    fun fallbacksOnlyForTheirModelsOnTheFirstPartyApi() {
        assertTrue(AnthropicNative.usesFallbacks("claude-opus-5-5", ""))
        assertTrue(AnthropicNative.usesFallbacks("claude-sonnet-5-5", "https://api.anthropic.com"))
        assertFalse(AnthropicNative.usesFallbacks("claude-haiku-5-5", ""))
        assertFalse(AnthropicNative.usesFallbacks("claude-opus-5-5", "https://proxy.test"))
        assertEquals("server-side-fallback-2026-07-01", AnthropicNative.headers("claude-opus-5-5", "")["anthropic-beta"])
        assertNull(AnthropicNative.headers("claude-haiku-5-5", "")["anthropic-beta"])
    }

    @Test
    fun photoRequestBecomesSystemImageBlockAndTools() {
        val chat = obj(
            """
            {"model":"claude-opus-5-5","messages":[
              {"role":"system","content":"你是饮食记录助手"},
              {"role":"user","content":[{"type":"text","text":"这是我这一餐的照片。"},{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,QUJD"}}]}
            ],"tools":[{"type":"function","function":{"name":"record_foods","description":"记录食物","parameters":{"type":"object","properties":{}}}}]}
            """,
        )
        val body = AnthropicNative.request(chat)
        assertEquals("claude-opus-5-5", body["model"]!!.jsonPrimitive.content)
        assertEquals(16000, body["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals("你是饮食记录助手", body["system"]!!.jsonPrimitive.content)
        val content = body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray
        assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        val source = content[1].jsonObject["source"]!!.jsonObject
        assertEquals("base64", source["type"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", source["media_type"]!!.jsonPrimitive.content)
        assertEquals("QUJD", source["data"]!!.jsonPrimitive.content)
        val tool = body["tools"]!!.jsonArray.single().jsonObject
        assertEquals("record_foods", tool["name"]!!.jsonPrimitive.content)
        assertEquals("object", tool["input_schema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("low", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        assertFalse("temperature" in body)
    }

    @Test
    fun toolLoopReplaysClaudesOwnBlocksAndGroupsResults() {
        val native = """
            {"content":[
              {"type":"thinking","thinking":"","signature":"SIG"},
              {"type":"text","text":"我来记录。"},
              {"type":"tool_use","id":"toolu_1","name":"log_water","input":{"ml":250}},
              {"type":"tool_use","id":"toolu_2","name":"log_food","input":{"name":"米饭"}}
            ],"stop_reason":"tool_use"}
        """
        val reply = OpenAiCompatibleClient.Reply(200, true, AnthropicNative.reply(native))
        assertEquals("我来记录。", reply.text())
        assertEquals(listOf("toolu_1", "toolu_2"), reply.toolCalls().map { it.id })
        assertEquals("""{"ml":250}""", reply.toolArguments("log_water"))

        val messages = listOf(
            obj("""{"role":"user","content":"喝了一杯水，吃了一碗饭"}"""),
            reply.assistantMessage()!!,
            obj("""{"role":"tool","tool_call_id":"toolu_1","content":"{\"status\":\"pending\"}"}"""),
            obj("""{"role":"tool","tool_call_id":"toolu_2","content":"{\"error\":\"not found\"}"}"""),
        )
        val next = AnthropicNative.request(JsonObject(mapOf("model" to Json.parseToJsonElement("\"claude-haiku-5-5\""), "messages" to JsonArray(messages))))
        val sent = next["messages"]!!.jsonArray
        assertEquals(listOf("user", "assistant", "user"), sent.map { it.jsonObject["role"]!!.jsonPrimitive.content })

        // The assistant turn goes back exactly as Claude sent it, thinking block and signature included.
        val replayed = sent[1].jsonObject["content"]!!.jsonArray
        assertEquals(Json.parseToJsonElement(native).jsonObject["content"], replayed)

        val results = sent[2].jsonObject["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("toolu_1", "toolu_2"), results.map { it["tool_use_id"]!!.jsonPrimitive.content })
        assertFalse("is_error" in results[0])
        assertEquals("true", results[1]["is_error"]!!.jsonPrimitive.content)
        assertFalse("fallbacks" in next)
    }

    @Test
    fun refusalNeverRunsTools() {
        val native = """{"content":[{"type":"tool_use","id":"toolu_1","name":"log_food","input":{}}],"stop_reason":"refusal"}"""
        val reply = OpenAiCompatibleClient.Reply(200, true, AnthropicNative.reply(native))
        assertTrue(reply.toolCalls().isEmpty())
        assertEquals("模型拒绝了这个请求。", reply.text())
    }

    @Test
    fun connectionTestUsesMessagesEndpointAndHeaders() = runTest {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            assertEquals("https://api.anthropic.com/v1/messages", request.url.toString())
            assertEquals("sk-ant-test", request.headers["x-api-key"])
            assertEquals("2026-10-21", request.headers["anthropic-version"])
            assertNull(request.headers[HttpHeaders.Authorization])
            val body = (request.body as TextContent).text
            if (body.contains("\"tools\"")) {
                respond("""{"content":[{"type":"tool_use","id":"toolu_9","name":"record_ping","input":{"value":42}}],"stop_reason":"tool_use"}""", HttpStatusCode.OK, json)
            } else {
                assertTrue(body.contains("\"base64\""))
                respond("""{"content":[{"type":"text","text":"红色"}],"stop_reason":"end_turn"}""", HttpStatusCode.OK, json)
            }
        }
        val config = AiConfig(provider = AiProvider.ANTHROPIC, model = "claude-haiku-5-5")
        assertTrue(config.isComplete)
        val report = OpenAiCompatibleClient(createHttpClient(engine)).testConnection(config, "sk-ant-test")
        assertTrue(report.allPassed, report.toString())
    }

    @Test
    fun presetsMatchSavedSettings() {
        assertEquals("google", AiPresets.match(AiConfig(provider = AiProvider.GOOGLE, model = "m")).id)
        assertEquals("anthropic", AiPresets.match(AiConfig(provider = AiProvider.ANTHROPIC, baseUrl = "https://proxy.test", model = "m")).id)
        assertEquals("deepseek", AiPresets.match(AiConfig(baseUrl = "https://api.deepseek.com/", model = "m")).id)
        assertEquals("custom", AiPresets.match(AiConfig(baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai", model = "m")).id)
        assertEquals(AiPresets.all.size, AiPresets.all.map { it.id }.toSet().size)
    }
}
