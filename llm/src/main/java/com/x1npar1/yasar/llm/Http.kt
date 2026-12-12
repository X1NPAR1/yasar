package com.x1npar1.yasar.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class HttpResult(val code: Int, val body: String, val retryAfterMs: Long?)

internal fun defaultHttpClient(): OkHttpClient =
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

/** Executes [request] as a cancellable coroutine; maps transport errors to [LlmException]. */
internal suspend fun OkHttpClient.await(request: Request): HttpResult =
    suspendCancellableCoroutine { cont ->
        val call = newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    val kind = if (e is InterruptedIOException) LlmErrorKind.TIMEOUT else LlmErrorKind.NETWORK
                    cont.resumeWithException(LlmException(kind, e.message ?: kind.name, cause = e))
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    response.use {
                        cont.resume(HttpResult(it.code, it.body?.string().orEmpty(), parseRetryAfter(it.header("Retry-After"))))
                    }
                }
            },
        )
    }

/**
 * Server-sent events: calls [onData] with each `data:` payload as it arrives. Returns null on success, or the
 * error [HttpResult] (status + body) so callers can classify it exactly like a non-streaming call.
 */
internal suspend fun OkHttpClient.sse(
    request: Request,
    onData: (String) -> Unit,
): HttpResult? =
    withContext(Dispatchers.IO) {
        val call = newCall(request)
        val job = coroutineContext[Job]
        val handle = job?.invokeOnCompletion { if (job.isCancelled) call.cancel() }
        try {
            call.execute().use { res ->
                if (res.code !in 200..299) return@withContext HttpResult(res.code, res.body?.string().orEmpty(), parseRetryAfter(res.header("Retry-After")))
                val source = res.body?.source() ?: return@withContext null
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (line.startsWith("data:")) {
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isNotEmpty()) onData(data)
                    }
                }
                null
            }
        } catch (e: IOException) {
            val kind = if (e is InterruptedIOException) LlmErrorKind.TIMEOUT else LlmErrorKind.NETWORK
            throw LlmException(kind, e.message ?: kind.name, cause = e)
        } finally {
            handle?.dispose()
        }
    }

internal fun parseRetryAfter(value: String?): Long? = value?.trim()?.toLongOrNull()?.times(1000)

/** Maps an HTTP status + body to an error kind; quota messages sometimes arrive as 400/402/403. */
internal fun classifyHttpError(result: HttpResult): LlmException {
    val body = result.body.lowercase()
    val quotaHint = listOf("quota", "rate limit", "rate_limit", "resource_exhausted", "credits", "insufficient", "too many requests")
    val unsupportedHint = listOf("does not support", "not supported", "unsupported", "function calling is not enabled", "image input")
    val kind =
        when {
            result.code == 429 || quotaHint.any { it in body } -> LlmErrorKind.QUOTA
            result.code in 500..599 -> LlmErrorKind.SERVER
            result.code == 408 -> LlmErrorKind.TIMEOUT
            result.code == 401 || (result.code == 403 && "permission" in body) || "api key not valid" in body -> LlmErrorKind.AUTH
            unsupportedHint.any { it in body } -> LlmErrorKind.UNSUPPORTED
            result.code == 404 -> LlmErrorKind.UNSUPPORTED
            else -> LlmErrorKind.BAD_REQUEST
        }
    return LlmException(kind, "HTTP ${result.code}: ${result.body.take(300)}", result.retryAfterMs)
}
