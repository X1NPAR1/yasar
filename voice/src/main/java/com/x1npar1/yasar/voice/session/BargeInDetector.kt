package com.x1npar1.yasar.voice.session

import com.x1npar1.yasar.voice.wake.EnergyGate

/**
 * Decides that the user is talking over Yaşar's voice. The recorder has echo cancellation on, but residual echo
 * remains, so this is deliberately stricter than the normal speech gate: a high level above the noise floor for
 * about a third of a second (short gaps between syllables allowed). Pure logic, unit tested.
 *
 * [process] returns the buffered audio (the start of the user's sentence) once barge-in is detected.
 */
class BargeInDetector(
    private val needFrames: Int = 10,
    private val minLevel: Double = 700.0,
) {
    private val gate = EnergyGate(openRatio = 4.0, minLevel = minLevel, hangoverFrames = 0)
    private val ring = ArrayDeque<ShortArray>()
    private var loud = 0
    private var gaps = 0

    fun reset() {
        ring.clear()
        loud = 0
        gaps = 0
    }

    fun process(
        frame: ShortArray,
        length: Int = frame.size,
    ): List<ShortArray>? {
        ring.addLast(frame.copyOf(length))
        if (ring.size > RING_FRAMES) ring.removeFirst()
        if (gate.process(frame, length)) {
            loud++
            gaps = 0
        } else if (loud > 0 && ++gaps > MAX_GAP) {
            loud = 0
            gaps = 0
        }
        if (loud < needFrames) return null
        val audio = ring.toList()
        reset()
        return audio
    }

    private companion object {
        const val RING_FRAMES = 25 // 750 ms: the whole start of the sentence
        const val MAX_GAP = 2
    }
}
