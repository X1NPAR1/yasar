package com.x1npar1.yasar.llm

import com.google.common.truth.Truth.assertThat
import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.llm.gemini.GeminiProvider
import com.x1npar1.yasar.llm.nvidia.NvidiaNimProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

class StreamingTest {
    private val keys = MapKeys(mapOf(ApiKeyType.GEMINI to "AIzaTESTKEY0000000000000000", ApiKeyType.NVIDIA to "nvapi-TESTKEY000000"))
    private lateinit var server: MockWebServer

    @Before fun up() {
        server = MockWebServer().apply { start() }
    }

    @After fun down() = server.shutdown()

    private fun sse(vararg events: String) =
        MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events.joinToString("") { "data: $it\n\n" })

    @Test fun `gemini streams text deltas and disables thinking on flash`() =
        runTest {
            server.enqueue(
                sse(
                    """{"candidates":[{"content":{"parts":[{"text":"Merhaba, "}]}}]}""",
                    """{"candidates":[{"content":{"parts":[{"text":"nasılsın?"}]}}],"usageMetadata":{"promptTokenCount":9,"candidatesTokenCount":4}}""",
                ),
            )
            val deltas = mutableListOf<String>()
            val p = GeminiProvider(keys, OkHttpClient(), server.url("/v1beta").toString().trimEnd('/'))
            val r = p.complete("gemini-2.5-flash", LlmRequest(listOf(ChatMessage(Role.USER, "selam")), onTextDelta = { deltas += it }))
            assertThat(deltas).containsExactly("Merhaba, ", "nasılsın?").inOrder()
            assertThat(r.text).isEqualTo("Merhaba, nasılsın?")
            assertThat(r.outputTokens).isEqualTo(4)
            val sent = server.takeRequest()
            assertThat(sent.path).contains(":streamGenerateContent?alt=sse")
            assertThat(sent.body.readUtf8()).contains("\"thinkingBudget\":0")
        }

    @Test fun `nim streams content, hides think block and assembles tool call`() =
        runTest {
            server.enqueue(
                sse(
                    """{"choices":[{"delta":{"content":"<think>plan"}}]}""",
                    """{"choices":[{"delta":{"content":"</think>Tamam"}}]}""",
                    """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"open_app","arguments":"{\"na"}}]}}]}""",
                    """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"me\":\"WhatsApp\"}"}}]}}]}""",
                    "[DONE]",
                ),
            )
            val deltas = mutableListOf<String>()
            val p = NvidiaNimProvider(keys, OkHttpClient(), server.url("/v1").toString().trimEnd('/'))
            val r = p.complete("m", LlmRequest(listOf(ChatMessage(Role.USER, "aç")), onTextDelta = { deltas += it }))
            assertThat(deltas.joinToString("")).isEqualTo("Tamam")
            assertThat(r.toolCalls.single().arguments["name"]).isEqualTo(JsonPrimitive("WhatsApp"))
            assertThat(server.takeRequest().body.readUtf8()).contains("\"stream\":true")
        }
}
