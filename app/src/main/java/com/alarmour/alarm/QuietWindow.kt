package com.alarmour.alarm

/**
 * "Silent while you're solving, loud again if you stop."
 *
 * Every interaction with the challenge silences the alarm for [idleMs]; each new one
 * restarts that window. Pure timing logic, so it can be unit-tested without a device.
 */
class QuietWindow(private val idleMs: Long = IDLE_MS) {
    private var lastInteraction: Long? = null

    fun interact(nowMs: Long) {
        lastInteraction = nowMs
    }

    /** Ring again at once (the user left the challenge screen). */
    fun end() {
        lastInteraction = null
    }

    fun isQuiet(nowMs: Long): Boolean = msUntilLoud(nowMs) > 0

    /** Milliseconds until the alarm must sound again; 0 if it should sound now. */
    fun msUntilLoud(nowMs: Long): Long {
        val last = lastInteraction ?: return 0
        return (last + idleMs - nowMs).coerceAtLeast(0)
    }

    companion object {
        const val IDLE_MS = 30_000L
    }
}
