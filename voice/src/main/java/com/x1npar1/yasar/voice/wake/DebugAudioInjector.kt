package com.x1npar1.yasar.voice.wake

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File

/**
 * Debug builds only: replaces microphone frames with 16 kHz mono PCM files dropped into `files/inject/`
 * (pushed with `adb shell run-as`), so the whole voice pipeline (wake → command → answer) can be tested on an
 * emulator without a real microphone. Release builds never create it.
 */
internal class DebugAudioInjector private constructor(private val dir: File) {
    private var pending: ShortArray? = null
    private var pos = 0
    private var lastScan = 0L
    private var noise = 1

    fun fill(
        frame: ShortArray,
        n: Int,
    ): Int {
        val now = System.currentTimeMillis()
        if (pending == null && now - lastScan > 500) {
            lastScan = now
            dir.listFiles()?.sortedBy { it.name }?.firstOrNull()?.let { f ->
                val b = f.readBytes()
                val start = if (f.name.endsWith(".wav")) 44 else 0
                pending = ShortArray((b.size - start) / 2) { i -> ((b[start + 2 * i].toInt() and 0xff) or (b[start + 2 * i + 1].toInt() shl 8)).toShort() }
                pos = 0
                f.delete()
            }
        }
        val p = pending
        for (i in 0 until n) {
            // Low dither so the emulator's all-zero mic is not mistaken for a blocked microphone.
            noise = noise * 1103515245 + 12345
            val dither = (noise shr 16) % 40
            frame[i] = if (p != null && pos < p.size) (p[pos++] + dither).coerceIn(-32768, 32767).toShort() else dither.toShort()
        }
        if (p != null && pos >= p.size) pending = null
        return n
    }

    companion object {
        fun forApp(context: Context): DebugAudioInjector? {
            if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return null
            return DebugAudioInjector(File(context.filesDir, "inject").apply { mkdirs() })
        }
    }
}
