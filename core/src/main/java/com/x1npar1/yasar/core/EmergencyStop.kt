package com.x1npar1.yasar.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide kill switch (prompt §2.1 "Acil durdurma"). The voice stop phrase, the notification STOP action
 * and the floating overlay button all call [stop]; the agent loop and TTS collect [requests] and abort at once.
 */
object EmergencyStop {
    private val mutableRequests = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val requests: SharedFlow<String> = mutableRequests.asSharedFlow()

    private val mutableAgentRunning = MutableStateFlow(false)

    /** True while an agent task runs; the overlay stop button is shown only then. */
    val agentRunning: StateFlow<Boolean> = mutableAgentRunning.asStateFlow()

    /** True while the main chat window is on screen; it has its own stop control, so overlays stay hidden. */
    val appVisible = MutableStateFlow(false)

    fun stop(source: String) {
        mutableRequests.tryEmit(source)
    }

    fun setAgentRunning(running: Boolean) {
        mutableAgentRunning.value = running
    }
}
