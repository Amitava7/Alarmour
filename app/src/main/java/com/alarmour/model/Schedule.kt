package com.alarmour.model

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

object Schedule {
    /**
     * The next moment strictly after [now] at which [alarm] should ring, honouring its
     * repeat days. A one-shot alarm rings at the next occurrence of its time of day.
     * Daylight-saving gaps are resolved by [ZonedDateTime.of] (shifted forward).
     */
    fun nextTrigger(alarm: Alarm, now: ZonedDateTime): ZonedDateTime {
        val zone: ZoneId = now.zone
        if (alarm.quickAt != null) return java.time.Instant.ofEpochMilli(alarm.quickAt).atZone(zone)
        val today = now.toLocalDate()
        for (offset in 0..7) {
            val date = today.plusDays(offset.toLong())
            if (alarm.repeats && !alarm.repeatsOn(date.dayOfWeek.mondayZero())) continue
            val candidate = ZonedDateTime.of(LocalDateTime.of(date, java.time.LocalTime.of(alarm.hour, alarm.minute)), zone)
            if (candidate.isAfter(now)) return candidate
        }
        // Unreachable for a valid alarm (a repeating one has at least one day set), but keep a sane answer.
        return now.plusDays(1)
    }

    fun DayOfWeek.mondayZero(): Int = value - 1
}
