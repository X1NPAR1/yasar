package com.x1npar1.yasar.voice.wake

import android.content.Context
import com.x1npar1.yasar.core.log.YasarLog
import kotlinx.coroutines.suspendCancellableCoroutine
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Fully on-device "Hey Yaşar" detector (prompt §2.2, §4): a Kaldi/Vosk recognizer constrained by a tiny
 * grammar of wake and stop phrases. No audio leaves the device; the cloud is only contacted after a wake.
 * See docs/ADR/0002-wake-word.md for why this beats a custom openWakeWord/Porcupine model for us.
 */
class VoskWakeWordEngine(private val context: Context) {
    private var model: Model? = null
    private var service: SpeechService? = null
    private var recognizer: Recognizer? = null

    val isLoaded get() = model != null
    val isListening get() = service != null

    suspend fun load() {
        if (model != null) return
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        model =
            suspendCancellableCoroutine { cont ->
                StorageService.unpack(
                    context,
                    ASSET_MODEL,
                    "model",
                    { m -> if (cont.isActive) cont.resume(m) },
                    { e: IOException -> if (cont.isActive) cont.resumeWithException(e) },
                )
            }
        YasarLog.i("Wake", "vosk model ready")
    }

    /**
     * Starts listening. [onHit] is invoked on the main thread. Restarting with a different matcher (e.g. to add
     * stop phrases while the assistant speaks, for barge-in) is cheap: the model stays loaded.
     */
    fun start(
        matcher: WakePhraseMatcher,
        includeStop: Boolean,
        onHit: (WakeHit) -> Unit,
    ) {
        val m = model ?: error("model not loaded")
        stop()
        val rec = Recognizer(m, SAMPLE_RATE, matcher.grammar(includeStop)).apply { setWords(true) }
        recognizer = rec
        service =
            SpeechService(rec, SAMPLE_RATE).also { svc ->
                svc.startListening(
                    object : RecognitionListener {
                        override fun onPartialResult(hypothesis: String?) {
                            hypothesis?.let { h -> matcher.onPartial(h).takeIf { it != WakeHit.NONE }?.let(::fire) }
                        }

                        override fun onResult(hypothesis: String?) {
                            hypothesis?.let { h -> matcher.onResult(h).takeIf { it != WakeHit.NONE }?.let(::fire) }
                        }

                        override fun onFinalResult(hypothesis: String?) = Unit

                        override fun onError(exception: Exception?) {
                            YasarLog.w("Wake", "vosk error", exception)
                        }

                        override fun onTimeout() = Unit

                        private fun fire(hit: WakeHit) {
                            // Reset so the same utterance does not fire twice via partial + final.
                            rec.reset()
                            onHit(hit)
                        }
                    },
                )
            }
    }

    fun pause(paused: Boolean) {
        service?.setPause(paused)
    }

    fun stop() {
        service?.stop()
        service?.shutdown()
        service = null
        recognizer?.close()
        recognizer = null
    }

    /**
     * Personalisation: listens with the full vocabulary and returns what the recognizer heard, so phrases the
     * model reliably hears for *this* user's "Hey Yaşar" can be added to the wake grammar.
     */
    suspend fun transcribeOnce(timeoutMs: Int = 4000): String? {
        val m = model ?: return null
        stop()
        val rec = Recognizer(m, SAMPLE_RATE)
        return try {
            suspendCancellableCoroutine { cont ->
                val svc = SpeechService(rec, SAMPLE_RATE)
                service = svc
                svc.startListening(
                    object : RecognitionListener {
                        override fun onPartialResult(hypothesis: String?) = Unit

                        override fun onResult(hypothesis: String?) {
                            val t = hypothesis?.substringAfter("\"text\" : \"")?.substringBefore("\"")?.trim()
                            if (!t.isNullOrBlank() && cont.isActive) cont.resume(t)
                        }

                        override fun onFinalResult(hypothesis: String?) {
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onError(exception: Exception?) {
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onTimeout() {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                    timeoutMs,
                )
                cont.invokeOnCancellation { svc.stop() }
            }
        } finally {
            stop()
            rec.close()
        }
    }

    fun release() {
        stop()
        model?.close()
        model = null
    }

    companion object {
        const val ASSET_MODEL = "model-tr"
        const val SAMPLE_RATE = 16000f
    }
}
