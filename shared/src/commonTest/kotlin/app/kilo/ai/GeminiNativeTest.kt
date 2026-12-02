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

class GeminiNativeTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun urlUsesTheDefaultAddressAndModel() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-4-hydrogen:generateContent",
            GeminiNative.url("", "gemini-4-hydrogen"),
        )
        assertEquals("https://x.test/v1/models/gemini-4-neon:generateContent", GeminiNative.url("https://x.test/v1/", "models/gemini-4-neon"))
    }

    @Test
    fun thinkingIsLowOnlyForGemini3And4() {
        assertEquals("low", GeminiNative.thinkingLevel("gemini-4-hydrogen"))
        assertEquals("low", GeminiNative.thinkingLevel("gemini-3.8-flash"))
        assertNull(GeminiNative.thinkingLevel("gemini-2.5-flash-lite"))
    }

    @Test
    fun photoRequestBecomesSystemInstructionInlineImageAndDeclarations() {
        val chat = obj(
            """
            {"model":"gemini-4-hydrogen","messages":[
              {"role":"system","content":"你是饮食记录助手"},
              {"role":"user","content":[{"type":"text","text":"这是我这一餐的照片。"},{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,QUJD"}}]}
            ],"tools":[{"type":"function","function":{"name":"record_foods","description":"记录食物","parameters":{"type":"object","properties":{"items":{"type":"array"}},"required":["items"]}}}]}
            """,
        )
        val native = GeminiNative.request(chat)
        assertEquals("你是饮食记录助手", native["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val contents = native["contents"]!!.jsonArray
        assertEquals(1, contents.size)
        val parts = contents[0].jsonObject["parts"]!!.jsonArray
        assertEquals("这是我这一餐的照片。", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        val image = parts[1].jsonObject["inlineData"]!!.jsonObject
        assertEquals("image/jpeg", image["mimeType"]!!.jsonPrimitive.content)
        assertEquals("QUJD", image["data"]!!.jsonPrimitive.content)
        val declaration = native["tools"]!!.jsonArray[0].jsonObject["functionDeclarations"]!!.jsonArray[0].jsonObject
        assertEquals("record_foods", declaration["name"]!!.jsonPrimitive.content)
        assertEquals("object", declaration["parametersJsonSchema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "low",
            native["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun replySkipsThoughtsAndKeepsTheCallSignature() {
        val native = """
            {"candidates":[{"content":{"role":"model","parts":[
              {"text":"先想一想","thought":true},
              {"functionCall":{"id":"fc1","name":"record_foods","args":{"items":[{"name":"米饭"}]}},"thoughtSignature":"SIG1"},
              {"text":"已记录"}
            ]},"finishReason":"STOP"}]}
        """
        val reply = OpenAiCompatibleClient.Reply(200, true, GeminiNative.reply(native))
        assertEquals("已记录", reply.text())
        assertEquals("""{"items":[{"name":"米饭"}]}""", reply.toolArguments("record_foods"))
        val call = reply.toolCalls().single()
        assertEquals("fc1", call.id)
        val sent = reply.assistantMessage()!!["tool_calls"]!!.jsonArray[0].jsonObject
        assertEquals("SIG1", sent["extra_content"]!!.jsonObject["google"]!!.jsonObject["thought_signature"]!!.jsonPrimitive.content)
    }

    @Test
    fun toolRoundTripSendsSignatureIdsAndObjectResponsesBack() {
        val native = """{"candidates":[{"content":{"role":"model","parts":[
            {"functionCall":{"id":"a","name":"log_water","args":{"ml":250}},"thoughtSignature":"SIG"},
            {"functionCall":{"name":"day_summary","args":{}}}
        ]}}]}"""
        val reply = OpenAiCompatibleClient.Reply(200, true, GeminiNative.reply(native))
        val calls = reply.toolCalls()
        val messages = buildList {
            add(obj("""{"role":"user","content":"喝了一杯水，今天还能吃多少"}"""))
            add(reply.assistantMessage()!!)
            add(obj("""{"role":"tool","tool_call_id":"${calls[0].id}","content":"{\"status\":\"pending\"}"}"""))
            add(obj("""{"role":"tool","tool_call_id":"${calls[1].id}","content":"还可以吃 1200 千卡"}"""))
        }
        val next = GeminiNative.request(JsonObject(mapOf("model" to Json.parseToJsonElement("\"gemini-4-hydrogen\""), "messages" to JsonArray(messages))))
        val contents = next["contents"]!!.jsonArray
        assertEquals(listOf("user", "model", "user"), contents.map { it.jsonObject["role"]!!.jsonPrimitive.content })

        val modelParts = contents[1].jsonObject["parts"]!!.jsonArray
        assertEquals("SIG", modelParts[0].jsonObject["thoughtSignature"]!!.jsonPrimitive.content)
        assertEquals("a", modelParts[0].jsonObject["functionCall"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals(250, modelParts[0].jsonObject["functionCall"]!!.jsonObject["args"]!!.jsonObject["ml"]!!.jsonPrimitive.content.toInt())
        // A call Gemini sent without an id gets no made-up id back.
        assertFalse("id" in modelParts[1].jsonObject["functionCall"]!!.jsonObject)

        // Both results travel in one user turn, named after their calls; plain text is wrapped in an object.
        val responses = contents[2].jsonObject["parts"]!!.jsonArray.map { it.jsonObject["functionResponse"]!!.jsonObject }
        assertEquals(listOf("log_water", "day_summary"), responses.map { it["name"]!!.jsonPrimitive.content })
        assertEquals("pending", responses[0]["response"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        assertEquals("还可以吃 1200 千卡", responses[1]["response"]!!.jsonObject["result"]!!.jsonPrimitive.content)
        assertFalse("id" in responses[1])
    }

    @Test
    fun connectionTestUsesTheNativeEndpointAndKeyHeader() = runTest {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-4-hydrogen:generateContent", request.url.toString())
            assertEquals("g-key", request.headers["x-goog-api-key"])
            assertNull(request.headers[HttpHeaders.Authorization])
            val body = (request.body as TextContent).text
            if (body.contains("functionDeclarations")) {
                respond("""{"candidates":[{"content":{"parts":[{"functionCall":{"name":"record_ping","args":{"value":42}}}]}}]}""", HttpStatusCode.OK, json)
            } else {
                assertTrue(body.contains("inlineData"))
                respond("""{"candidates":[{"content":{"parts":[{"text":"红色"}]}}]}""", HttpStatusCode.OK, json)
            }
        }
        val config = AiConfig(provider = AiProvider.GOOGLE, baseUrl = "", model = "gemini-4-hydrogen")
        assertTrue(config.isComplete)
        val report = OpenAiCompatibleClient(createHttpClient(engine)).testConnection(config, "g-key")
        assertTrue(report.allPassed, report.toString())
    }

    @Test
    fun googleErrorsReadLikeOtherProviders() = runTest {
        val engine = MockEngine {
            respond(
                """{"error":{"code":402,"message":"Your prepayment credits are depleted.","status":"RESOURCE_EXHAUSTED"}}""",
                HttpStatusCode.PaymentRequired,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val config = AiConfig(provider = AiProvider.GOOGLE, model = "gemini-4-neon")
        val reply = OpenAiCompatibleClient(createHttpClient(engine)).complete(config, "g-key", obj("""{"model":"gemini-4-neon","messages":[]}"""))
        assertEquals("HTTP 402 · Your prepayment credits are depleted.", reply.describe())
    }
}
