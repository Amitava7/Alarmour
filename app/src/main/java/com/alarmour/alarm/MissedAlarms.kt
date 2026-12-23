package com.alarmour.alarm

/** Works out which armed alarms Android never delivered. Pure, so it can be unit-tested. */
object MissedAlarms {
    /** A delivery this late is no longer "about to arrive". */
    const val GRACE_MS = 2 * 60_000L

    /** @param armed alarm id to the time (epoch ms) it should have fired; delivered alarms are removed from it. */
    fun find(armed: Map<Int, Long>, nowMs: Long): Map<Int, Long> = armed.filterValues { it < nowMs - GRACE_MS }
}
