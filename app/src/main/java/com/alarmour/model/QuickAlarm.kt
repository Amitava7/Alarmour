package com.alarmour.model

import java.time.ZonedDateTime

/** "Ring in 35 minutes": a one-off alarm counted from now, removed once it is turned off. */
object QuickAlarm {
    const val MAX_MINUTES = 12 * 60

    /** Pressing +5 or +10 again keeps adding, up to [MAX_MINUTES]. */
    fun add(totalMinutes: Int, more: Int): Int = (totalMinutes + more).coerceIn(0, MAX_MINUTES)

    fun create(id: Int, minutes: Int, now: ZonedDateTime): Alarm = ringAt(Alarm(id, 0, 0), now.plusMinutes(minutes.toLong()))

    /** Used for snoozing too: the same quick alarm, counting down again. */
    fun ringAt(alarm: Alarm, at: ZonedDateTime): Alarm = alarm.copy(
        hour = at.hour, minute = at.minute, enabled = true, quickAt = at.toInstant().toEpochMilli(),
    )

    /** Quick alarms with nothing left to do: already rung, or due longer than [graceMs] ago. */
    fun finished(state: AlarmState, nowMs: Long, graceMs: Long, ringingId: Int): List<Alarm> =
        state.alarms.filter { a ->
            a.quickAt != null && a.id != ringingId && (!a.enabled || a.quickAt < nowMs - graceMs)
        }
}
