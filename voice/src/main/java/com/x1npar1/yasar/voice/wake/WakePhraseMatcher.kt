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
    private val wake =
        (wakePhrases + BUILTIN_VARIANTS).map { spellable(norm(it)) }
            // A single short word ("yaşar", "hey") would wake on ordinary speech; require at least two words.
            .filter { it.split(' ').size >= 2 }
            .distinct()
    private val stop = stopPhrases.map(::norm).filter { it.isNotBlank() }

    /** Grammar for Vosk: every phrase plus [unk] so that other speech maps to garbage instead of a false wake. */
    fun grammar(includeStop: Boolean): String {
        val phrases = (wake + if (includeStop) stop else emptyList()).distinct() + "[unk]"
        return phrases.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
    }

    /** Every word of the matched phrase must be at least this confident (sensitivity 0 → 0.75, 1 → 0.35). */
    val minConfidence: Double get() = (0.75 - sensitivity * 0.4).coerceIn(0.3, 0.8)

    /** Partial results are ignored: waking on half-heard audio was the main source of false wakes. */
    @Suppress("UNUSED_PARAMETER")
    fun onPartial(raw: String): WakeHit = WakeHit.NONE

    fun onResult(raw: String): WakeHit {
        val o = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return WakeHit.NONE
        val text = norm(o["text"]?.jsonPrimitive?.contentOrNull ?: return WakeHit.NONE)
        val words =
            o["result"]?.jsonArray?.mapNotNull { w ->
                val obj = w.jsonObject
                val word = obj["word"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                norm(word) to (obj["conf"]?.jsonPrimitive?.doubleOrNull ?: 1.0)
            }
        return classify(text, words)
    }

    private fun classify(
        text: String,
        words: List<Pair<String, Double>>?,
    ): WakeHit {
        if (text.isBlank() || text == "[unk]") return WakeHit.NONE
        val tokens = text.split(' ').filter { it.isNotBlank() }
        val unknown = tokens.count { it == "[unk]" }
        val clean = tokens.filter { it != "[unk]" }.joinToString(" ")
        fun confident(phrase: String): Boolean {
            if (words == null) return true
            val needed = phrase.split(' ')
            // Locate the phrase in the word list and require every one of its words to be confident.
            for (i in 0..(words.size - needed.size)) {
                if (needed.indices.all { words[i + it].first == needed[it] }) {
                    // "hey/ey/hay" are short and unstressed; Vosk scores them 0.3-0.6 even when clearly said
                    // (measured), which silently rejected real "Hey Yaşar"s. Only the name itself must be confident.
                    return needed.indices.all { words[i + it].second >= if (needed[it] in FILLERS) FILLER_CONFIDENCE else minConfidence }
                }
            }
            return false
        }
        // The phrase must be most of what was said: a long sentence that merely contains it is not a wake.
        fun dominant(phrase: String) = unknown <= phrase.split(' ').size * 2
        stop.firstOrNull { clean == it || clean.endsWith(" $it") || clean.startsWith("$it ") }
            ?.let { if (confident(it)) return WakeHit.STOP }
        wake.firstOrNull { clean == it || clean.startsWith("$it ") || clean.endsWith(" $it") || clean.contains(" $it ") }
            ?.let { if (confident(it) && dominant(it)) return WakeHit.WAKE }
        return WakeHit.NONE
    }

    /** Rewrites words the small model cannot spell into ones it can ("yaşo" → "yaş o"). */
    private fun spellable(s: String) = s.split(' ').joinToString(" ") { if (it == "yaşo") "yaş o" else it }

    private fun norm(s: String) = s.lowercase(java.util.Locale.forLanguageTag("tr")).trim().replace(Regex("\\s+"), " ")

    private companion object {
        val FILLERS = setOf("hey", "hay", "ey")
        const val FILLER_CONFIDENCE = 0.15

        // "yaşo" is not in the Vosk vocabulary, but "yaş" + "o" are, so the two-word form catches it.
        val BUILTIN_VARIANTS = listOf("hey yaşar", "hay yaşar", "ey yaşar", "hey yaşa", "hey yaş o", "hay yaş o", "yaş o", "ey yaş o")
    }
}
