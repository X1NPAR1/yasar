package com.x1npar1.yasar.voice.wake

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Cheap voice-activity gate in front of the recognizer: the expensive Kaldi decoder only sees audio while
 * someone is speaking, so a quiet room costs almost no CPU (the main battery fix). Pure logic, unit tested.
 *
 * The noise floor follows the ambient level slowly (fast down, slow up), and speech is declared when a frame
 * is clearly above it. A short hangover keeps the gate open between words.
 */
class EnergyGate(
    private val openRatio: Double = 3.0,
    private val minLevel: Double = 120.0,
    private val hangoverFrames: Int = 24,
) {
    var noiseFloor = 300.0
        private set
    private var hangover = 0
    var isOpen = false
        private set

    /** Returns true while the gate is open (feed this frame to the recognizer). */
    fun process(frame: ShortArray, length: Int = frame.size): Boolean {
        val level = rms(frame, length)
        val loud = level > max(minLevel, noiseFloor * openRatio)
        if (loud) {
            isOpen = true
            hangover = hangoverFrames
        } else {
            // Track ambient noise only outside speech so a long sentence does not raise the floor.
            noiseFloor = if (level < noiseFloor) noiseFloor * 0.9 + level * 0.1 else noiseFloor * 0.995 + level * 0.005
            noiseFloor = noiseFloor.coerceAtLeast(30.0)
            if (hangover > 0) hangover-- else isOpen = false
        }
        return isOpen
    }

    companion object {
        fun rms(frame: ShortArray, length: Int = frame.size): Double {
            if (length <= 0) return 0.0
            var sum = 0.0
            for (i in 0 until length) {
                val s = frame[i].toDouble()
                sum += s * s
            }
            return sqrt(sum / length)
        }

        fun isSilent(frame: ShortArray, length: Int = frame.size): Boolean {
            for (i in 0 until length) if (frame[i].toInt() != 0) return false
            return true
        }
    }
}
