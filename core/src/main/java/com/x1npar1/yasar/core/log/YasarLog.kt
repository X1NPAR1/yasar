package com.x1npar1.yasar.core.log

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Central logger. Every message passes through [SecretMasker]; a ring buffer feeds the developer screen. */
object YasarLog {
    private const val TAG = "Yasar"
    private const val MAX = 300
    private val mutableBuffer = MutableStateFlow<List<String>>(emptyList())
    val buffer: StateFlow<List<String>> = mutableBuffer.asStateFlow()

    @Volatile
    var debugEnabled: Boolean = false

    fun d(
        scope: String,
        msg: String,
    ) = write(Log.DEBUG, scope, msg)

    fun i(
        scope: String,
        msg: String,
    ) = write(Log.INFO, scope, msg)

    fun w(
        scope: String,
        msg: String,
        t: Throwable? = null,
    ) = write(Log.WARN, scope, msg + describe(t))

    fun e(
        scope: String,
        msg: String,
        t: Throwable? = null,
    ) = write(Log.ERROR, scope, msg + describe(t))

    private fun describe(t: Throwable?) = t?.let { " : ${it.javaClass.simpleName} ${it.message}" } ?: ""

    private fun write(
        level: Int,
        scope: String,
        raw: String,
    ) {
        val msg = SecretMasker.mask(raw)
        if (level >= Log.INFO || debugEnabled) {
            runCatching { Log.println(level, TAG, "[$scope] $msg") }
        }
        mutableBuffer.update { (it + "[$scope] $msg").takeLast(MAX) }
    }
}
