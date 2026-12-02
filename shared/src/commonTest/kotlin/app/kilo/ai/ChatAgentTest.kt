package app.kilo.ai

import app.kilo.data.ActionPayload
import app.kilo.data.FoodItemPayload
import app.kilo.data.FoodPayload
import app.kilo.data.decodePayload
import app.kilo.data.encode
import app.kilo.data.nutrition
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatAgentTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val config = AiConfig(baseUrl = "https://example.test/v1", model = "m")

    @Test
    fun runsToolLoopAndKeepsThoughtSignatures() = runTest {
        val bodies = mutableListOf<String>()
        val engine = MockEngine { request ->
            val body = (request.body as TextContent).text
            bodies += body
            if (bodies.size == 1) {
                respond(
                    """{"choices":[{"message":{"role":"assistant","content":null,"annotations":[],
                       "tool_calls":[{"id":"c1","type":"function","extra_content":{"google":{"thought_signature":"sig"}},
                       "function":{"name":"log_water","arguments":"{\"ml\":250}"}}]}}]}""",
                    HttpStatusCode.OK,
                    json,
                )
            } else {
                respond("""{"choices":[{"message":{"role":"assistant","content":"已生成记录,请确认。"}}]}""", HttpStatusCode.OK, json)
            }
        }
        val calls = mutableListOf<ToolCall>()
        val result = ChatAgent(OpenAiCompatibleClient(createHttpClient(engine))).run(
            config = config,
            apiKey = "k",
            systemPrompt = "sys",
            history = emptyList(),
            userContent = JsonPrimitive("喝了一杯水"),
            tools = ChatTools.definitions,
            handler = { call ->
                calls += call
                """{"status":"pending_confirmation"}"""
            },
        )
        assertEquals(AgentResult.Done("已生成记录,请确认。"), result)
        assertEquals(listOf(ToolCall("c1", "log_water", "{\"ml\":250}")), calls)

        val second = Json.parseToJsonElement(bodies[1]).jsonObject["messages"]!!.jsonArray
        val assistant = second[2].jsonObject
        assertEquals("assistant", assistant["role"]!!.jsonPrimitive.content)
        assertNull(assistant["annotations"])
        assertTrue(assistant.toString().contains("thought_signature"))
        val tool = second[3].jsonObject
        assertEquals("tool", tool["role"]!!.jsonPrimitive.content)
        assertEquals("c1", tool["tool_call_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun authErrorAsksForSetup() = runTest {
        val engine = MockEngine { respond("""{"error":{"message":"bad key"}}""", HttpStatusCode.Unauthorized, json) }
        val result = ChatAgent(OpenAiCompatibleClient(createHttpClient(engine))).run(
            config, "k", "sys", emptyList(), JsonPrimitive("hi"), ChatTools.definitions, { "{}" },
        )
        val failed = assertIs<AgentResult.Failed>(result)
        assertTrue(failed.needsSetup)
    }

    @Test
    fun stopsAfterMaxSteps() = runTest {
        var requests = 0
        val engine = MockEngine {
            requests++
            respond(
                """{"choices":[{"message":{"role":"assistant","content":"查一下","tool_calls":[{"id":"x","type":"function","function":{"name":"get_weight_trend","arguments":"{}"}}]}}]}""",
                HttpStatusCode.OK,
                json,
            )
        }
        val result = ChatAgent(OpenAiCompatibleClient(createHttpClient(engine))).run(
            config, null, "sys", emptyList(), JsonPrimitive("体重"), ChatTools.definitions, { """{"result":"ok"}""" }, maxSteps = 3,
        )
        assertEquals(3, requests)
        assertEquals(AgentResult.Done("查一下"), result)
    }

    @Test
    fun toolArgsAreLenient() {
        val today = LocalDate(2026, 11, 22)
        assertEquals(today, ChatToolArgs.date(null, today))
        assertEquals(LocalDate(2026, 11, 21), ChatToolArgs.date("昨天", today))
        assertEquals(LocalDate(2026, 11, 20), ChatToolArgs.date("2026-11-20", today))
        assertNull(ChatToolArgs.date("2026-11-23", today))
        assertNull(ChatToolArgs.date("2026-09-01", today))
        val args = Json.parseToJsonElement("""{"kg":"72.4kg","ml":250.0}""").jsonObject
        assertEquals(72.4, ChatToolArgs.double(args, "kg")!!, 1e-9)
        assertEquals(250, ChatToolArgs.int(args, "ml"))
    }

    @Test
    fun foodPayloadRoundTripsAndScales() {
        val payload = ActionPayload.Food(
            FoodPayload("LUNCH", 20_000, listOf(FoodItemPayload("米饭", "1 碗", 150.0, 100.0, 116.0, 2.6, 25.9, 0.3, 0.9, 7, true))),
        )
        val back = decodePayload(payload.type, payload.encode())
        assertEquals(payload, back)
        assertEquals(174.0, (back as ActionPayload.Food).value.items.single().nutrition.kcal, 1e-9)
    }
}
