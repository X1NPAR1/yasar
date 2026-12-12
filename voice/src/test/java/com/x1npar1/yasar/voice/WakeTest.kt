package com.x1npar1.yasar.voice

import com.google.common.truth.Truth.assertThat
import com.x1npar1.yasar.voice.wake.EnergyGate
import com.x1npar1.yasar.voice.wake.WakeHit
import com.x1npar1.yasar.voice.wake.WakePhraseMatcher
import org.junit.Test
import kotlin.math.sin

class WakeTest {
    private val m = WakePhraseMatcher(listOf("hey yaşar", "hey yaşo", "yaşo"), listOf("yaşar dur", "dur"), 0.5f)

    private fun res(vararg w: Pair<String, Double>): String =
        """{"result":[${w.joinToString(",") { "{\"conf\":${it.second},\"word\":\"${it.first}\"}" }}],"text":"${w.joinToString(" ") { it.first }}"}"""

    @Test fun `wakes on hey yasar and yaso forms`() {
        assertThat(m.onResult(res("hey" to 0.9, "yaşar" to 0.9))).isEqualTo(WakeHit.WAKE)
        assertThat(m.onResult(res("yaş" to 0.8, "o" to 0.8))).isEqualTo(WakeHit.WAKE)
        assertThat(m.onResult(res("hey" to 0.8, "yaş" to 0.8, "o" to 0.8))).isEqualTo(WakeHit.WAKE)
    }

    @Test fun `grammar never contains out of vocabulary yaso or single words`() {
        val g = m.grammar(false)
        assertThat(g).doesNotContain("yaşo")
        assertThat(g).contains("\"hey yaş o\"")
        assertThat(g).doesNotContain("\"yaşar\"")
    }

    @Test fun `rejects low confidence and long sentences`() {
        assertThat(m.onResult(res("hey" to 0.3, "yaşar" to 0.4))).isEqualTo(WakeHit.NONE)
        val sentence = res("[unk]" to 1.0, "[unk]" to 1.0, "[unk]" to 1.0, "[unk]" to 1.0, "[unk]" to 1.0, "hey" to 0.9, "yaşar" to 0.9)
        assertThat(m.onResult(sentence)).isEqualTo(WakeHit.NONE)
        assertThat(m.onPartial("""{"partial":"hey yaşar"}""")).isEqualTo(WakeHit.NONE)
    }

    @Test fun `stop phrase is detected`() {
        assertThat(m.onResult(res("yaşar" to 0.9, "dur" to 0.9))).isEqualTo(WakeHit.STOP)
    }

    @Test fun `conversation continues within 30 minutes and restarts after`() {
        val p = com.x1npar1.yasar.voice.session.ConversationPolicy
        val now = 10_000_000_000L
        assertThat(p.choose(5L, now - 10 * 60_000, now)).isEqualTo(5L)
        assertThat(p.choose(5L, now - 31 * 60_000, now)).isEqualTo(now)
        assertThat(p.choose(5L, null, now)).isEqualTo(5L)
        assertThat(p.choose(null, null, now)).isEqualTo(now)
    }

    @Test fun `speech text strips markdown`() {
        val c = com.x1npar1.yasar.voice.session.SpeechText.clean(listOf("**Kısaca:**", "- bir", "- iki `kod` [link](http://x)").joinToString("\n"))
        assertThat(c).doesNotContain("*")
        assertThat(c).doesNotContain("`")
        assertThat(c).contains("link")
        assertThat(c).doesNotContain("http")
    }

    @Test fun `energy gate stays closed in silence and opens on speech`() {
        val gate = EnergyGate()
        val quiet = ShortArray(480) { ((it % 7) - 3).toShort() }
        repeat(100) { assertThat(gate.process(quiet)).isFalse() }
        val loud = ShortArray(480) { (6000 * sin(it / 5.0)).toInt().toShort() }
        assertThat(gate.process(loud)).isTrue()
        // Hangover keeps it open briefly, then it closes again.
        repeat(30) { gate.process(quiet) }
        assertThat(gate.isOpen).isFalse()
        assertThat(EnergyGate.isSilent(ShortArray(480))).isTrue()
    }

    @Test fun `barge-in needs sustained loud speech`() {
        val d = com.x1npar1.yasar.voice.session.BargeInDetector()
        val quiet = ShortArray(480) { ((it % 7) - 3).toShort() }
        val loud = ShortArray(480) { (8000 * sin(it / 5.0)).toInt().toShort() }
        repeat(50) { assertThat(d.process(quiet)).isNull() }
        repeat(3) { assertThat(d.process(loud)).isNull() } // a cough is not an interruption
        repeat(10) { d.process(quiet) }
        var hit: List<ShortArray>? = null
        repeat(12) { hit = hit ?: d.process(loud) }
        assertThat(hit).isNotNull()
        assertThat(hit!!.size).isAtLeast(10)
    }

    @Test fun `soft hey with a clear name still wakes`() {
        // Measured on Turkish TTS audio: "hey" 0.37, "yaşar" 1.0.
        assertThat(m.onResult(res("hey" to 0.37, "yaşar" to 1.0))).isEqualTo(WakeHit.WAKE)
        assertThat(m.onResult(res("hey" to 0.9, "yaşar" to 0.3))).isEqualTo(WakeHit.NONE)
    }
}
