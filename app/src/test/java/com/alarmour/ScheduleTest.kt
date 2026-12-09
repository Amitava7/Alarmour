package com.alarmour

import com.alarmour.model.Alarm
import com.alarmour.model.Schedule
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    // Wednesday 9 December 2026, 07:30
    private val now = ZonedDateTime.of(2026, 12, 9, 7, 30, 0, 0, zone)

    private fun at(day: Int, h: Int, m: Int, z: ZoneId = zone) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, z)

    @Test fun oneShotLaterToday() {
        assertEquals(at(9, 8, 0), Schedule.nextTrigger(Alarm(1, 8, 0), now))
    }

    @Test fun oneShotEarlierTodayRollsToTomorrow() {
        assertEquals(at(10, 6, 0), Schedule.nextTrigger(Alarm(1, 6, 0), now))
    }

    @Test fun exactlyNowRollsToTomorrow() {
        assertEquals(at(10, 7, 30), Schedule.nextTrigger(Alarm(1, 7, 30), now))
    }

    @Test fun weekdaysOnWednesdayAfterTimeGoesToThursday() {
        val weekdays = Alarm(1, 7, 0, days = 0b0011111)
        assertEquals(at(10, 7, 0), Schedule.nextTrigger(weekdays, now))
    }

    @Test fun weekdaysFromFridayEveningSkipToMonday() {
        val weekdays = Alarm(1, 7, 0, days = 0b0011111)
        val fridayEvening = at(11, 20, 0)
        assertEquals(at(14, 7, 0), Schedule.nextTrigger(weekdays, fridayEvening))
    }

    @Test fun weeklySameDayPassedGoesToNextWeek() {
        val wednesdays = Alarm(1, 7, 0, days = 1 shl 2)
        assertEquals(at(16, 7, 0), Schedule.nextTrigger(wednesdays, now))
    }

    @Test fun sundayBit() {
        val sundays = Alarm(1, 9, 0, days = 1 shl 6)
        assertEquals(at(13, 9, 0), Schedule.nextTrigger(sundays, now))
    }

    @Test fun daylightSavingGapIsShiftedForward() {
        val ny = ZoneId.of("America/New_York")
        // 8 March 2026: clocks jump 02:00 -> 03:00.
        val before = ZonedDateTime.of(2026, 3, 8, 1, 0, 0, 0, ny)
        val trigger = Schedule.nextTrigger(Alarm(1, 2, 30), before)
        assertEquals(ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, ny), trigger)
    }
}
