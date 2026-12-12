package com.x1npar1.yasar.voice.stt

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.x1npar1.yasar.core.log.YasarLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Android SpeechRecognizer wrapper (prompt §3 STT). Uses the platform's own end-of-speech detection (VAD),
 * streams partial transcripts for the overlay and reports the mic level for the orb animation.
 * Prefers the on-device recognizer when available (Android 12+ / Google app offline Turkish pack).
 */
class SpeechInput(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    suspend fun listen(
        preferOffline: Boolean,
        language: String = "tr-TR",
        silenceMs: Long = 1500,
        onPartial: (String) -> Unit = {},
        onLevel: (Float) -> Unit = {},
    ): String? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val r = create(preferOffline)
                recognizer = r
                val intent =
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
                    }
                r.setRecognitionListener(
                    object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) = Unit

                        override fun onBeginningOfSpeech() = Unit

                        override fun onRmsChanged(rmsdB: Float) = onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))

                        override fun onBufferReceived(buffer: ByteArray?) = Unit

                        override fun onEndOfSpeech() = Unit

                        override fun onError(error: Int) {
                            YasarLog.d("STT", "error $error")
                            finish(null)
                        }

                        override fun onResults(results: Bundle?) {
                            finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onPartial)
                        }

                        override fun onEvent(
                            eventType: Int,
                            params: Bundle?,
                        ) = Unit

                        private fun finish(text: String?) {
                            destroy()
                            if (cont.isActive) cont.resume(text?.trim()?.takeIf { it.isNotEmpty() })
                        }
                    },
                )
                cont.invokeOnCancellation { android.os.Handler(context.mainLooper).post { destroy() } }
                r.startListening(intent)
            }
        }

    private fun create(preferOffline: Boolean): SpeechRecognizer =
        if (preferOffline && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }

    fun destroy() {
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    companion object {
        fun available(context: Context) = SpeechRecognizer.isRecognitionAvailable(context)
    }
}
