package com.x1npar1.yasar.voice.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.x1npar1.yasar.core.log.YasarLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Android TextToSpeech in Turkish. [speak] suspends until the utterance finishes and is cancellable,
 * which is how barge-in and the emergency stop cut speech instantly. Long answers are split into
 * sentences so speech starts quickly and can be interrupted between sentences.
 */
class SpeechOutput(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val pending = mutableMapOf<String, (Boolean) -> Unit>()
    private val tts: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            ready.complete(status == TextToSpeech.SUCCESS)
        }

    @Volatile
    var speaking = false
        private set

    init {
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    speaking = true
                }

                override fun onDone(id: String?) = complete(id, true)

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = complete(id, false)

                override fun onStop(
                    id: String?,
                    interrupted: Boolean,
                ) = complete(id, false)
            },
        )
        tts.setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
    }

    private fun complete(
        id: String?,
        ok: Boolean,
    ) {
        speaking = false
        synchronized(pending) { pending.remove(id) }?.invoke(ok)
    }

    suspend fun init(
        language: String,
        rate: Float,
        pitch: Float,
    ): Boolean {
        if (!ready.await()) return false
        val res = tts.setLanguage(Locale.forLanguageTag(if (language == "tr") "tr-TR" else language))
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            YasarLog.w("TTS", "language $language not available")
            return false
        }
        return true
    }

    suspend fun speak(text: String) {
        if (!ready.await()) return
        for (sentence in split(text)) {
            val ok = speakOne(sentence)
            if (!ok) break
        }
    }

    private suspend fun speakOne(text: String): Boolean =
        suspendCancellableCoroutine { cont ->
            val id = UUID.randomUUID().toString()
            synchronized(pending) { pending[id] = { ok -> if (cont.isActive) cont.resume(ok) } }
            cont.invokeOnCancellation { stop() }
            val r = tts.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), id)
            if (r != TextToSpeech.SUCCESS) complete(id, false)
        }

    fun stop() {
        tts.stop()
        speaking = false
        val callbacks = synchronized(pending) { pending.values.toList().also { pending.clear() } }
        callbacks.forEach { it(false) }
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }

    companion object {
        /** Splits at sentence ends but keeps short fragments together. Visible for tests. */
        fun split(text: String): List<String> {
            val parts = text.split(Regex("(?<=[.!?…])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            val out = mutableListOf<String>()
            for (p in parts) {
                if (out.isNotEmpty() && out.last().length < 25) out[out.lastIndex] = out.last() + " " + p else out += p
            }
            return out.ifEmpty { listOf(text) }
        }
    }
}
