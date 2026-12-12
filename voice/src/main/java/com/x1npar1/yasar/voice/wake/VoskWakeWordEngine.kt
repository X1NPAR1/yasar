package com.x1npar1.yasar.voice.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.max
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
    @Volatile private var worker: Thread? = null

    @Volatile private var runFlag: AtomicBoolean? = null
    private val main = Handler(Looper.getMainLooper())

    /** Receives every captured frame (on the audio thread) while a command or barge-in is being captured. */
    fun interface FrameTap {
        fun onFrame(frame: ShortArray, length: Int)
    }

    @Volatile var tap: FrameTap? = null

    /** False while a command is captured: the wake decoder is skipped, so only the tap sees the audio. */
    @Volatile var decoding = true

    @Volatile private var swap: Pair<WakePhraseMatcher, Boolean>? = null

    @Volatile private var hitHandler: ((WakeHit) -> Unit)? = null

    val isLoaded get() = model != null
    val isListening get() = worker?.isAlive == true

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
     * Starts listening on a single AudioRecord owned by this engine. Audio passes through an [EnergyGate] so the
     * decoder only runs while someone speaks; [onHit] is delivered on the main thread. [onMicBlocked] reports when
     * Android delivers pure silence (background "while-in-use" mic restriction) and when audio comes back.
     * Restarting with another matcher (barge-in stop words) only swaps the recognizer thread, never leaks one.
     */
    @SuppressLint("MissingPermission")
    fun start(
        matcher: WakePhraseMatcher,
        includeStop: Boolean,
        onMicBlocked: (Boolean) -> Unit = {},
        onHit: (WakeHit) -> Unit,
    ) {
        val m = model ?: error("model not loaded")
        hitHandler = onHit
        if (isListening) {
            // Keep the one recorder alive (re-creating it from the background can lose mic access); swap grammar only.
            swap = matcher to includeStop
            return
        }
        stop()
        val grammar = matcher.grammar(includeStop)
        val running = AtomicBoolean(true)
        runFlag = running
        val t =
            thread(name = "yasar-wake", priority = Thread.NORM_PRIORITY - 1) {
                val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec =
                    runCatching {
                        AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, FRAME * 8))
                    }.getOrNull()
                if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                    YasarLog.w("Wake", "AudioRecord unavailable")
                    rec?.release()
                    main.post { onMicBlocked(true) }
                    return@thread
                }
                // Echo cancellation lets the user talk over Yaşar's own voice (barge-in) without it hearing itself.
                runCatching { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true }
                var activeMatcher = matcher
                var recognizer = Recognizer(m, SAMPLE_RATE, grammar).apply { setWords(true) }
                val gate = EnergyGate()
                val preroll = ArrayDeque<ShortArray>()
                val frame = ShortArray(FRAME)
                var feeding = false
                var silentFrames = 0
                var blocked = false
                var cooldownUntil = 0L
                val debugLog = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                fun deliver(json: String) {
                    if (SystemClock.elapsedRealtime() < cooldownUntil) return
                    val hit = activeMatcher.onResult(json)
                    if (debugLog) android.util.Log.i("YasarWake", "heard=${json.replace('\n', ' ')} hit=$hit")
                    if (hit != WakeHit.NONE) {
                        cooldownUntil = SystemClock.elapsedRealtime() + COOLDOWN_MS
                        main.post { hitHandler?.invoke(hit) }
                    }
                }
                try {
                    rec.startRecording()
                    val debugInject = DebugAudioInjector.forApp(context)
                    while (running.get()) {
                        var n: Int
                        if (debugInject != null) {
                            // Emulators without audio can block in read(); pace injected audio in real time instead.
                            rec.read(frame, 0, FRAME, AudioRecord.READ_NON_BLOCKING)
                            Thread.sleep(30)
                            n = debugInject.fill(frame, FRAME)
                        } else {
                            n = rec.read(frame, 0, FRAME)
                        }
                        if (n <= 0) continue
                        // A silenced (blocked) mic returns exact zeros; real rooms never do for 10 s.
                        if (EnergyGate.isSilent(frame, n)) {
                            if (++silentFrames == BLOCKED_FRAMES && !blocked) {
                                blocked = true
                                main.post { onMicBlocked(true) }
                            }
                        } else {
                            silentFrames = 0
                            if (blocked) {
                                blocked = false
                                main.post { onMicBlocked(false) }
                            }
                        }
                        swap?.let { (nm, stopToo) ->
                            swap = null
                            recognizer.close()
                            activeMatcher = nm
                            recognizer = Recognizer(m, SAMPLE_RATE, nm.grammar(stopToo)).apply { setWords(true) }
                            feeding = false
                            preroll.clear()
                        }
                        tap?.onFrame(frame, n)
                        if (!decoding) {
                            if (feeding) {
                                feeding = false
                                recognizer.reset()
                            }
                            continue
                        }
                        val open = gate.process(frame, n)
                        if (open) {
                            if (!feeding) {
                                feeding = true
                                for (p in preroll) recognizer.acceptWaveForm(p, p.size)
                                preroll.clear()
                            }
                            if (recognizer.acceptWaveForm(frame, n)) deliver(recognizer.result)
                        } else {
                            if (feeding) {
                                feeding = false
                                deliver(recognizer.finalResult)
                                recognizer.reset()
                            }
                            preroll.addLast(frame.copyOf(n))
                            if (preroll.size > PREROLL_FRAMES) preroll.removeFirst()
                        }
                    }
                } catch (e: Exception) {
                    YasarLog.w("Wake", "listen loop failed", e)
                } finally {
                    runCatching { rec.stop() }
                    rec.release()
                    recognizer.close()
                }
            }
        worker = t
    }

    fun stop() {
        runFlag?.set(false)
        runFlag = null
        worker?.let { if (it !== Thread.currentThread()) it.join(1500) }
        worker = null
        service?.stop()
        service?.shutdown()
        service = null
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
        private const val RATE = 16000
        private const val FRAME = 480 // 30 ms
        private const val PREROLL_FRAMES = 14 // ~420 ms of audio before the gate opened
        private const val BLOCKED_FRAMES = 333 // ~10 s of exact zeros
        private const val COOLDOWN_MS = 2000L
    }
}
