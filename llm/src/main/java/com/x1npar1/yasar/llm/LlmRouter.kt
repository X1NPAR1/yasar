package com.x1npar1.yasar.llm

import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.data.settings.ChainModel
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.llm.nvidia.ModelCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.min

/** Simple chat vs. screen automation; used for optional task routing (prompt §6.3). */
enum class TaskKind { CHAT, AUTOMATION }

sealed interface RouterEvent {
    data class Switched(val from: String?, val to: String, val reason: LlmErrorKind) : RouterEvent

    data class Exhausted(val lastError: String) : RouterEvent
}

/** Persists one row per attempt so the usage dashboard can chart requests, tokens, errors and failovers. */
fun interface UsageRecorder {
    suspend fun record(
        provider: LlmProviderId,
        model: String,
        response: LlmResponse?,
        error: LlmException?,
        failoverFrom: String?,
    )
}

class AllProvidersExhaustedException(message: String) : Exception(message)

/**
 * Picks the strongest available model for each request and fails over down the chain on quota/5xx/timeout/
 * unsupported errors (prompt §6.2). Failed models enter a cooldown that honours Retry-After or grows
 * exponentially; every request starts again from the top, so the chain returns to the best model once its
 * cooldown has expired.
 */
class LlmRouter(
    private val providers: Map<LlmProviderId, LlmProvider>,
    private val settings: SettingsSource,
    private val recorder: UsageRecorder,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val cooldownUntil = mutableMapOf<String, Long>()
    private val failureStreak = mutableMapOf<String, Int>()
    private val discovered = mutableMapOf<LlmProviderId, List<ChainModel>>()
    private val lock = Mutex()
    private var lastGood: String? = null

    private val mutableEvents = MutableSharedFlow<RouterEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<RouterEvent> = mutableEvents.asSharedFlow()

    suspend fun complete(
        request: LlmRequest,
        kind: TaskKind = TaskKind.AUTOMATION,
    ): LlmResponse {
        val candidates = candidates(request, kind)
        if (candidates.isEmpty()) {
            throw AllProvidersExhaustedException("Kullanılabilir model yok (API anahtarı veya model zinciri ayarlanmamış ya da hepsi beklemede)")
        }
        var lastError: LlmException? = null
        var failedFrom: String? = null
        val benched = mutableSetOf<LlmProviderId>()
        for (m in candidates) {
            val key = key(m)
            if (m.provider in benched) continue
            val provider = providers.getValue(m.provider)
            try {
                val response = provider.complete(m.id, request)
                lock.withLock {
                    failureStreak.remove(key)
                    if (failedFrom != null && lastGood != key) {
                        mutableEvents.tryEmit(RouterEvent.Switched(failedFrom, key, lastError?.kind ?: LlmErrorKind.SERVER))
                    }
                    lastGood = key
                }
                recorder.record(m.provider, m.id, response, null, failedFrom)
                return response
            } catch (e: CancellationException) {
                throw e
            } catch (e: LlmException) {
                YasarLog.w("Router", "$key failed: ${e.kind} ${e.message}")
                recorder.record(m.provider, m.id, null, e, failedFrom)
                lastError = e
                if (failedFrom == null) failedFrom = key
                penalize(m, e)
                if (e.kind == LlmErrorKind.AUTH) benched += m.provider
                if (e.kind == LlmErrorKind.BAD_REQUEST && !request.needsTools && !request.needsVision) break
            }
        }
        val msg = lastError?.message ?: "bilinmeyen hata"
        mutableEvents.tryEmit(RouterEvent.Exhausted(msg))
        throw AllProvidersExhaustedException(msg)
    }

    /** Ordered, capability-filtered, non-cooling candidates. Visible for tests and the chain editor preview. */
    suspend fun candidates(
        request: LlmRequest,
        kind: TaskKind,
    ): List<ChainModel> {
        val s = settings.current()
        val now = clock()
        val configured = s.providerOrder.filter { providers[it]?.isConfigured() == true }
        val ordered =
            configured.flatMap { pid ->
                s.chain.filter { it.provider == pid }.ifEmpty { discover(pid) }
            }
        var list =
            ordered.filter { m ->
                m.enabled &&
                    (!request.needsTools || m.tools) &&
                    (!request.needsVision || m.vision) &&
                    lock.withLock { (cooldownUntil[key(m)] ?: 0L) <= now && (cooldownUntil[providerKey(m.provider)] ?: 0L) <= now }
            }
        if (s.taskRouting && kind == TaskKind.CHAT && list.size > 1) {
            // Plain chat does not need the flagship: prefer the smallest capable model, keep the rest as fallback.
            list = list.sortedBy { ModelCapabilities.sizeB(it.id).takeIf { b -> b > 0 } ?: Double.MAX_VALUE }
        }
        return list
    }

    private suspend fun discover(pid: LlmProviderId): List<ChainModel> {
        discovered[pid]?.let { return it }
        val models =
            runCatching { ModelCapabilities.recommendedOrder(providers.getValue(pid).listModels()) }
                .onFailure { YasarLog.w("Router", "model discovery failed for $pid", it) }
                .getOrDefault(emptyList())
                .map { ChainModel(it.provider, it.id, true, it.tools, it.vision, it.contextTokens) }
        if (models.isNotEmpty()) discovered[pid] = models
        return models
    }

    private suspend fun penalize(
        m: ChainModel,
        e: LlmException,
    ) = lock.withLock {
        val now = clock()
        when (e.kind) {
            LlmErrorKind.AUTH -> cooldownUntil[providerKey(m.provider)] = now + AUTH_COOLDOWN_MS
            LlmErrorKind.BAD_REQUEST -> Unit
            LlmErrorKind.UNSUPPORTED -> cooldownUntil[key(m)] = now + UNSUPPORTED_COOLDOWN_MS
            else -> {
                val streak = (failureStreak[key(m)] ?: 0) + 1
                failureStreak[key(m)] = streak
                val backoff = min(BASE_COOLDOWN_MS shl (streak - 1).coerceAtMost(5), MAX_COOLDOWN_MS)
                cooldownUntil[key(m)] = now + (e.retryAfterMs ?: backoff)
            }
        }
    }

    fun cooldowns(): Map<String, Long> = cooldownUntil.filterValues { it > clock() }

    fun resetCooldowns() {
        cooldownUntil.clear()
        failureStreak.clear()
    }

    fun invalidateDiscovery() = discovered.clear()

    private fun key(m: ChainModel) = "${m.provider}/${m.id}"

    private fun providerKey(p: LlmProviderId) = "$p/*"

    companion object {
        const val BASE_COOLDOWN_MS = 30_000L
        const val MAX_COOLDOWN_MS = 15 * 60_000L
        const val AUTH_COOLDOWN_MS = 10 * 60_000L
        const val UNSUPPORTED_COOLDOWN_MS = 60 * 60_000L
    }
}
