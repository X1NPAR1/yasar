package com.x1npar1.yasar.voice.stt

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.voice.wake.EnergyGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/** Where the session gets microphone frames from: the wake engine's single, always-open recorder. */
fun interface FrameSource {
    /** Installs (or with null removes) the consumer of 16 kHz mono PCM frames. */
    fun setTap(tap: ((ShortArray, Int) -> Unit)?)
}

/** Outcome of one streamed recognition; [Unsupported] means the platform recognizer cannot take our audio. */
sealed interface StreamResult {
    data class Text(val text: String) : StreamResult

    data object NoSpeech : StreamResult

    data object Unsupported : StreamResult
}

/**
 * Speech-to-text fed from our own recorder (Android 13+ `EXTRA_AUDIO_SOURCE`), the way ChatGPT/Gemini voice
 * modes work: the recognizer never opens the microphone itself, so it keeps working with the app in the
 * background or the screen off (Android only blocks *new* background mic access, our recorder is already open),
 * and nothing competes with the wake engine for the mic.
 *
 * End of speech is decided here with an energy endpointer (shorter than the platform's 1.5 s default), which is
 * most of the perceived "thinking" delay after the user stops talking.
 */
class StreamRecognizer(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    suspend fun listen(
        source: FrameSource,
        preferOffline: Boolean,
        language: String,
        noSpeechTimeoutMs: Long,
        endSilenceMs: Long = 800,
        onPartial: (String) -> Unit = {},
        onLevel: (Float) -> Unit = {},
        onSpeechStart: () -> Unit = {},
        initial: List<ShortArray> = emptyList(),
    ): StreamResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return StreamResult.Unsupported
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val pipe = ParcelFileDescriptor.createPipe()
                val out: OutputStream = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
                val queue = LinkedBlockingQueue<ByteArray>()
                val eof = ByteArray(0)
                // Pipe writes can block until the recognizer reads; never block the audio thread.
                thread(name = "yasar-stt-pipe", isDaemon = true) {
                        try {
                            while (true) {
                                val b = queue.take()
                                if (b === eof) break
                                out.write(b)
                            }
                        } catch (_: Exception) {
                        } finally {
                            runCatching { out.close() }
                        }
                    }
                val gate = EnergyGate(openRatio = 2.5, hangoverFrames = 0)
                val frameMs = 30L
                var elapsed = 0L
                var speechFrames = 0
                var started = false
                var silentMs = 0L
                var ended = false
                var gotPartial = false
                var finished = false
                val finals = mutableListOf<String>()
                var current = ""

                fun spokenSoFar(): String? = (finals + current).filter { it.isNotBlank() }.joinToString(" ").trim().ifEmpty { null }

                fun finish(r: StreamResult) {
                    if (finished) return
                    finished = true
                    source.setTap(null)
                    queue.offer(eof)
                    destroy()
                    runCatching { pipe[0].close() }
                    if (cont.isActive) cont.resume(r)
                }

                fun endInput() {
                    if (ended) return
                    ended = true
                    source.setTap(null)
                    queue.offer(eof)
                }
                val main = android.os.Handler(context.mainLooper)
                val onFrame: (ShortArray, Int) -> Unit = { frame, n ->
                    queue.offer(toBytes(frame, n))
                    elapsed += frameMs
                    val level = EnergyGate.rms(frame, n)
                    val loud = gate.process(frame, n)
                    main.post { onLevel((level / 3000.0).toFloat().coerceIn(0f, 1f)) }
                    if (loud) {
                        speechFrames++
                        silentMs = 0
                        if (!started && speechFrames >= 8) { // 240 ms: longer than the 120 ms wake chime
                            started = true
                            main.post(onSpeechStart)
                        }
                    } else if (started) {
                        silentMs += frameMs
                    }
                    when {
                        started && silentMs >= endSilenceMs -> main.post { endInput() }
                        !started && elapsed >= noSpeechTimeoutMs -> main.post { finish(StreamResult.NoSpeech) }
                        elapsed >= MAX_UTTERANCE_MS -> main.post { endInput() }
                    }
                }
                // Audio captured before we got here (right after the wake word, or while talking over Yaşar) goes
                // through the same endpointer first, so the start of the sentence is never lost.
                initial.forEach { onFrame(it, it.size) }
                source.setTap(onFrame)

                val r =
                    if (preferOffline && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    } else {
                        SpeechRecognizer.createSpeechRecognizer(context)
                    }
                recognizer = r
                val intent =
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                        // We decide the end ourselves; keep the recognizer from cutting the user off earlier.
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, endSilenceMs + 1500L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, endSilenceMs + 1500L)
                    }
                r.setRecognitionListener(
                    object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) = Unit

                        override fun onBeginningOfSpeech() = Unit

                        override fun onRmsChanged(rmsdB: Float) = Unit

                        override fun onBufferReceived(buffer: ByteArray?) = Unit

                        override fun onEndOfSpeech() = Unit

                        override fun onError(error: Int) {
                            YasarLog.d("STT", "stream error $error partial=$gotPartial")
                            finish(
                                when {
                                    // Recognizers that cannot read a caller-provided source fail at once.
                                    !gotPartial && !started && error in UNSUPPORTED_ERRORS -> StreamResult.Unsupported
                                    else -> StreamResult.NoSpeech
                                },
                            )
                        }

                        override fun onResults(results: Bundle?) {
                            // Some recognizers end with an empty bundle after streaming partials; the last partial is the text.
                            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: spokenSoFar()
                            finish(if (t.isNullOrEmpty()) StreamResult.NoSpeech else StreamResult.Text(t))
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val b = partialResults ?: return
                            // Streaming recognizers send each finished segment here with "final_result" and keep the
                            // still-changing words in UNSTABLE_TEXT; the closing onResults can then be empty.
                            val stable = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                            val unstable = b.getStringArrayList("android.speech.extra.UNSTABLE_TEXT")?.firstOrNull()?.trim().orEmpty()
                            if (b.getBoolean("final_result", false)) {
                                if (stable.isNotEmpty()) finals += stable
                                current = ""
                            } else {
                                current = listOf(stable, unstable).filter { it.isNotEmpty() }.joinToString(" ")
                            }
                            val shown = spokenSoFar()
                            if (!shown.isNullOrEmpty()) {
                                gotPartial = true
                                onPartial(shown)
                            }
                        }

                        override fun onEvent(
                            eventType: Int,
                            params: Bundle?,
                        ) = Unit
                    },
                )
                cont.invokeOnCancellation {
                    main.post {
                        source.setTap(null)
                        queue.offer(eof)
                        destroy()
                        runCatching { pipe[0].close() }
                    }
                }
                r.startListening(intent)
            }
        }
    }

    private fun toBytes(
        frame: ShortArray,
        n: Int,
    ): ByteArray {
        val bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = frame[i].toInt()
            bytes[2 * i] = (v and 0xff).toByte()
            bytes[2 * i + 1] = (v shr 8 and 0xff).toByte()
        }
        return bytes
    }

    fun destroy() {
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    private companion object {
        const val MAX_UTTERANCE_MS = 20_000L
        val UNSUPPORTED_ERRORS = setOf(SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_AUDIO, 12, 13, 14)
    }
}
