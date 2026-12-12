package com.x1npar1.yasar.llm

import com.google.common.truth.Truth.assertThat
import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.llm.gemini.GeminiProvider
import com.x1npar1.yasar.llm.nvidia.ModelCapabilities
import com.x1npar1.yasar.llm.nvidia.NvidiaNimProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

internal class MapKeys(val map: Map<ApiKeyType, String>) : KeyStore {
    override fun get(type: ApiKeyType) = map[type]

    override fun set(
        type: ApiKeyType,
        value: String?,
    ) = Unit

    override val changes = MutableStateFlow(0)
}

class ProvidersTest {
    private lateinit var server: MockWebServer
    private val keys = MapKeys(mapOf(ApiKeyType.GEMINI to "AIzaTESTKEY0000000000000000", ApiKeyType.NVIDIA to "nvapi-TESTKEY000000"))
    private val tool = ToolSpec("open_app", "Uygulama aç", JsonObject(mapOf("type" to JsonPrimitive("object"))))

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After fun tearDown() = server.shutdown()

    @Test
    fun `nim parses tool calls and strips think tags`() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"choices":[{"message":{"content":"<think>plan</think>Tamam","tool_calls":[{"id":"c1","type":"function","function":{"name":"open_app","arguments":"{\"name\":\"WhatsApp\"}"}}]}}],"usage":{"prompt_tokens":12,"completion_tokens":3}}""",
                ),
            )
            val p = NvidiaNimProvider(keys, OkHttpClient(), server.url("/v1").toString().trimEnd('/'))
            val r = p.complete("m", LlmRequest(listOf(ChatMessage(Role.USER, "aç")), listOf(tool)))
            assertThat(r.text).isEqualTo("Tamam")
            assertThat(r.toolCalls.single().name).isEqualTo("open_app")
            assertThat(r.toolCalls.single().arguments["name"]).isEqualTo(JsonPrimitive("WhatsApp"))
            assertThat(r.inputTokens).isEqualTo(12)
            val sent = server.takeRequest()
            assertThat(sent.getHeader("Authorization")).isEqualTo("Bearer nvapi-TESTKEY000000")
            assertThat(sent.body.readUtf8()).contains("\"tool_choice\":\"auto\"")
        }

    @Test
    fun `nim 429 maps to quota with retry-after`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "7").setBody("Too Many Requests"))
            val p = NvidiaNimProvider(keys, OkHttpClient(), server.url("/v1").toString().trimEnd('/'))
            try {
                p.complete("m", LlmRequest(listOf(ChatMessage(Role.USER, "x"))))
                fail("expected")
            } catch (e: LlmException) {
                assertThat(e.kind).isEqualTo(LlmErrorKind.QUOTA)
                assertThat(e.retryAfterMs).isEqualTo(7000)
            }
        }

    @Test
    fun `gemini parses function call and sends key in header not url`() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"open_app","args":{"name":"Spotify"}}}]}}],"usageMetadata":{"promptTokenCount":20,"candidatesTokenCount":4}}""",
                ),
            )
            val p = GeminiProvider(keys, OkHttpClient(), server.url("/v1beta").toString().trimEnd('/'))
            val r = p.complete("gemini-x", LlmRequest(listOf(ChatMessage(Role.SYSTEM, "sys"), ChatMessage(Role.USER, "spotify aç")), listOf(tool)))
            assertThat(r.toolCalls.single().arguments["name"]).isEqualTo(JsonPrimitive("Spotify"))
            assertThat(r.provider).isEqualTo(LlmProviderId.GEMINI)
            val sent = server.takeRequest()
            assertThat(sent.path).doesNotContain("key=")
            val body = sent.body.readUtf8()
            assertThat(body).contains("systemInstruction")
            assertThat(body).contains("functionDeclarations")
        }

    @Test
    fun `gemini 503 maps to server error`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(503).setBody("overloaded"))
            val p = GeminiProvider(keys, OkHttpClient(), server.url("/v1beta").toString().trimEnd('/'))
            try {
                p.complete("g", LlmRequest(listOf(ChatMessage(Role.USER, "x"))))
                fail("expected")
            } catch (e: LlmException) {
                assertThat(e.kind).isEqualTo(LlmErrorKind.SERVER)
            }
        }

    @Test
    fun `capabilities heuristics rank big tool models first and drop embeddings`() {
        val ids = listOf("nvidia/nv-embedqa-e5-v5", "meta/llama-3.1-8b-instruct", "meta/llama-3.1-405b-instruct", "meta/llama-3.2-90b-vision-instruct", "some/tiny-chat")
        val infos = ids.filter(ModelCapabilities::isChatModel).map { ModelCapabilities.infer(LlmProviderId.NVIDIA, it) }
        assertThat(infos.map { it.id }).doesNotContain("nvidia/nv-embedqa-e5-v5")
        val ordered = ModelCapabilities.recommendedOrder(infos).map { it.id }
        assertThat(ordered.first()).isEqualTo("meta/llama-3.1-405b-instruct")
        assertThat(ordered.last()).isEqualTo("some/tiny-chat")
        assertThat(infos.first { "vision" in it.id }.vision).isTrue()
        assertThat(ModelCapabilities.sizeB("mixtral-8x22b-instruct")).isEqualTo(176.0)
    }
}
