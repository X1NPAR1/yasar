package com.x1npar1.yasar.llm

import com.google.common.truth.Truth.assertThat
import com.x1npar1.yasar.data.settings.ChainModel
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.data.settings.YasarSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertThrows
import org.junit.Test

private class FakeSettings(s: YasarSettings) : SettingsSource {
    override val settings = MutableStateFlow(s)

    override suspend fun current() = settings.first()

    override suspend fun update(transform: (YasarSettings) -> YasarSettings) {
        settings.value = transform(settings.value)
    }
}

/** Scripted provider: each model id maps to a queue of outcomes (null = success). */
private class ScriptedProvider(
    override val id: LlmProviderId,
    private val script: MutableMap<String, ArrayDeque<LlmException?>>,
    private val configured: Boolean = true,
) : LlmProvider {
    val calls = mutableListOf<String>()

    override fun isConfigured() = configured

    override suspend fun listModels() = emptyList<ModelInfo>()

    override suspend fun complete(
        model: String,
        request: LlmRequest,
    ): LlmResponse {
        calls += model
        script[model]?.removeFirstOrNull()?.let { throw it }
        return LlmResponse("ok from $model", emptyList(), 10, 5, id, model)
    }
}

class LlmRouterTest {
    private var now = 1_000_000L
    private val records = mutableListOf<Pair<String, Boolean>>()
    private val recorder = UsageRecorder { _, model, _, err, _ -> records += model to (err == null) }
    private val tool = ToolSpec("open_app", "x", JsonObject(emptyMap()))

    private fun chain(vararg m: ChainModel) =
        FakeSettings(YasarSettings(providerOrder = listOf(LlmProviderId.NVIDIA, LlmProviderId.GEMINI), chain = m.toList(), taskRouting = false))

    private val big = ChainModel(LlmProviderId.NVIDIA, "big-405b", tools = true, vision = false)
    private val mid = ChainModel(LlmProviderId.NVIDIA, "mid-70b", tools = true, vision = true)
    private val small = ChainModel(LlmProviderId.NVIDIA, "small-8b", tools = true, vision = false)
    private val gem = ChainModel(LlmProviderId.GEMINI, "gem-flash", tools = true, vision = true)

    private fun req(vision: Boolean = false) =
        LlmRequest(listOf(ChatMessage(Role.USER, "hi", imagePngBase64 = if (vision) "AAAA" else null)), listOf(tool))

    @Test
    fun `quota on first model fails over to next and emits switch`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to ArrayDeque(listOf(null, LlmException(LlmErrorKind.QUOTA, "429")))))
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big, mid, small), recorder) { now }
            assertThat(router.complete(req()).model).isEqualTo("big-405b")
            val res = router.complete(req())
            assertThat(res.model).isEqualTo("mid-70b")
            assertThat(nv.calls).containsExactly("big-405b", "big-405b", "mid-70b").inOrder()
        }

    @Test
    fun `cooled model is skipped and returns after cooldown`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to ArrayDeque(listOf(LlmException(LlmErrorKind.SERVER, "503")))))
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big, mid), recorder) { now }
            assertThat(router.complete(req()).model).isEqualTo("mid-70b")
            assertThat(router.complete(req()).model).isEqualTo("mid-70b")
            now += LlmRouter.BASE_COOLDOWN_MS + 1
            assertThat(router.complete(req()).model).isEqualTo("big-405b")
        }

    @Test
    fun `retry-after header overrides exponential backoff`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to ArrayDeque(listOf(LlmException(LlmErrorKind.QUOTA, "429", retryAfterMs = 120_000)))))
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big, mid), recorder) { now }
            router.complete(req())
            now += 60_000
            assertThat(router.complete(req()).model).isEqualTo("mid-70b")
            now += 61_000
            assertThat(router.complete(req()).model).isEqualTo("big-405b")
        }

    @Test
    fun `backoff grows exponentially on repeated failures`() =
        runTest {
            val q = ArrayDeque<LlmException?>(List(3) { LlmException(LlmErrorKind.TIMEOUT, "t") })
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to q))
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big, mid), recorder) { now }
            router.complete(req())
            now += 31_000
            router.complete(req()) // second failure -> 60s
            now += 31_000
            router.complete(req())
            assertThat(nv.calls.count { it == "big-405b" }).isEqualTo(2)
        }

    @Test
    fun `vision request only uses vision models`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf())
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big, mid, small), recorder) { now }
            assertThat(router.complete(req(vision = true)).model).isEqualTo("mid-70b")
        }

    @Test
    fun `falls through providers in configured order`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to ArrayDeque(listOf(LlmException(LlmErrorKind.QUOTA, "q")))))
            val g = ScriptedProvider(LlmProviderId.GEMINI, mutableMapOf())
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv, LlmProviderId.GEMINI to g), chain(big, gem), recorder) { now }
            assertThat(router.complete(req()).model).isEqualTo("gem-flash")
        }

    @Test
    fun `auth error benches whole provider`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to ArrayDeque(listOf(LlmException(LlmErrorKind.AUTH, "401")))))
            val g = ScriptedProvider(LlmProviderId.GEMINI, mutableMapOf())
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv, LlmProviderId.GEMINI to g), chain(big, mid, gem), recorder) { now }
            assertThat(router.complete(req()).model).isEqualTo("gem-flash")
            assertThat(nv.calls).containsExactly("big-405b")
        }

    @Test
    fun `unconfigured provider is ignored and exhaustion throws`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf(), configured = false)
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big), recorder) { now }
            assertThrows(AllProvidersExhaustedException::class.java) { kotlinx.coroutines.runBlocking { router.complete(req()) } }
        }

    @Test
    fun `usage is recorded for each attempt`() =
        runTest {
            val nv = ScriptedProvider(LlmProviderId.NVIDIA, mutableMapOf("big-405b" to ArrayDeque(listOf(LlmException(LlmErrorKind.QUOTA, "q")))))
            val router = LlmRouter(mapOf(LlmProviderId.NVIDIA to nv), chain(big, mid), recorder) { now }
            router.complete(req())
            assertThat(records).containsExactly("big-405b" to false, "mid-70b" to true).inOrder()
        }
}
