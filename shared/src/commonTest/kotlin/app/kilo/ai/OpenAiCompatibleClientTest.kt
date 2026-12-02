package app.kilo.ai

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OpenAiCompatibleClientTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val config = AiConfig(baseUrl = "https://example.test/v1/", model = "test-model")

    private fun HttpRequestData.bodyText(): String = (body as TextContent).text

    @Test
    fun chatUrlIsJoinedOnce() {
        assertEquals("https://x.test/v1/chat/completions", OpenAiCompatibleClient.chatUrl("https://x.test/v1/"))
        assertEquals("https://x.test/v1/chat/completions", OpenAiCompatibleClient.chatUrl("https://x.test/v1/chat/completions"))
    }

    @Test
    fun allChecksPass() = runTest {
        val engine = MockEngine { request ->
            assertEquals("https://example.test/v1/chat/completions", request.url.toString())
            assertEquals("Bearer sk-test", request.headers[HttpHeaders.Authorization])
            val body = request.bodyText()
            if (body.contains("\"tools\"")) {
                respond(
                    """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"1","type":"function","function":{"name":"record_ping","arguments":"{\"value\":42}"}}]}}]}""",
                    HttpStatusCode.OK,
                    json,
                )
            } else {
                assertTrue(body.contains("image_url"))
                respond("""{"choices":[{"message":{"role":"assistant","content":"红色"}}]}""", HttpStatusCode.OK, json)
            }
        }
        val report = OpenAiCompatibleClient(createHttpClient(engine)).testConnection(config, "sk-test")
        assertTrue(report.allPassed, report.toString())
    }

    @Test
    fun authFailureStopsAfterFirstCheck() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"message":"Invalid API key"}}""", HttpStatusCode.Unauthorized, json)
        }
        val report = OpenAiCompatibleClient(createHttpClient(engine)).testConnection(config, "bad")
        val fail = assertIs<CheckResult.Fail>(report.reachable)
        assertEquals("HTTP 401 · Invalid API key", fail.message)
        assertEquals(CheckResult.Skipped, report.tools)
        assertEquals(CheckResult.Skipped, report.vision)
    }

    @Test
    fun textOnlyModelFailsVisionAndToolChecks() = runTest {
        val engine = MockEngine { request ->
            if (request.bodyText().contains("image_url")) {
                respond("""{"error":{"message":"image input is not supported"}}""", HttpStatusCode.BadRequest, json)
            } else {
                respond("""{"choices":[{"message":{"role":"assistant","content":"42"}}]}""", HttpStatusCode.OK, json)
            }
        }
        val report = OpenAiCompatibleClient(createHttpClient(engine)).testConnection(config, null)
        assertEquals(CheckResult.Pass, report.reachable)
        assertEquals(CheckResult.Fail("模型没有调用工具"), report.tools)
        assertEquals(CheckResult.Fail("HTTP 400 · image input is not supported"), report.vision)
    }
}
