package com.x1npar1.yasar.voice.session

/** Which conversation the next message belongs to. Pure so the 30-minute rule is unit tested. */
object ConversationPolicy {
    const val IDLE_MS = 30 * 60_000L

    /**
     * @param current conversation currently selected (or the latest stored one), null if none exists
     * @param lastMessageAt timestamp of its newest message, null if it is still empty
     */
    fun choose(
        current: Long?,
        lastMessageAt: Long?,
        now: Long,
    ): Long =
        when {
            current == null -> now
            lastMessageAt == null -> current
            now - lastMessageAt > IDLE_MS -> now
            else -> current
        }
}
