package com.x1npar1.yasar.voice.wake

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What a Vosk result means for us. Pure logic, unit tested. */
enum class WakeHit { NONE, WAKE, STOP }

/**
 * Interprets Vosk JSON results against the wake and stop phrase lists.
 * [sensitivity] 0..1: higher accepts partial results and lower word confidence (more wakes, more false wakes).
 */
class WakePhraseMatcher(
    wakePhrases: List<String>,
    stopPhrases: List<String>,
    private val sensitivity: Float,
) {
    private val json = Json { ignoreUnknownKeys = true }
    // Always-on acoustic variants of "Hey Yaşar" the small Turkish model tends to hear, on top of the user's list.
    private val wake = (wakePhrases + BUILTIN_VARIANTS).map(::norm).filter { it.isNotBlank() }.distinct()
    private val stop = stopPhrases.map(::norm).filter { it.isNotBlank() }

    /** Grammar for Vosk: every phrase plus [unk] so that other speech maps to garbage instead of a false wake. */
    fun grammar(includeStop: Boolean): String {
        val phrases = (wake + if (includeStop) stop else emptyList()).distinct() + "[unk]"
        return phrases.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
    }

    val minConfidence: Double get() = (0.85 - sensitivity * 0.6).coerceIn(0.25, 0.9)

    fun onPartial(raw: String): WakeHit {
        if (sensitivity < PARTIAL_THRESHOLD) return WakeHit.NONE
        val text = runCatching { json.parseToJsonElement(raw).jsonObject["partial"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: return WakeHit.NONE
        return classify(norm(text), confidence = null)
    }

    fun onResult(raw: String): WakeHit {
        val o = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return WakeHit.NONE
        val text = o["text"]?.jsonPrimitive?.contentOrNull ?: return WakeHit.NONE
        val conf =
            o["result"]?.jsonArray?.mapNotNull { it.jsonObject["conf"]?.jsonPrimitive?.doubleOrNull }?.takeIf { it.isNotEmpty() }?.average()
        return classify(norm(text), conf)
    }

    private fun classify(
        text: String,
        confidence: Double?,
    ): WakeHit {
        if (text.isBlank() || text == "[unk]") return WakeHit.NONE
        if (confidence != null && confidence < minConfidence) return WakeHit.NONE
        val clean = text.replace("[unk]", " ").replace(Regex("\\s+"), " ").trim()
        if (stop.any { clean == it || clean.endsWith(" $it") }) return WakeHit.STOP
        if (wake.any { clean == it || clean.endsWith(" $it") || clean.startsWith("$it ") || clean.contains(" $it ") }) return WakeHit.WAKE
        return WakeHit.NONE
    }

    private fun norm(s: String) = s.lowercase(java.util.Locale.forLanguageTag("tr")).trim().replace(Regex("\\s+"), " ")

    private companion object {
        // Partial results make waking feel instant; only the most conservative setting waits for the final result.
        const val PARTIAL_THRESHOLD = 0.3f
        val BUILTIN_VARIANTS = listOf("hey yaşar", "hay yaşar", "he yaşar", "ey yaşar", "hey yaşa", "hey yaşam")
    }
}
