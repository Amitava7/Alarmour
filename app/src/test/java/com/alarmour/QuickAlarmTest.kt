package com.alarmour

import com.alarmour.data.AlarmCodec
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmState
import com.alarmour.model.QuickAlarm
import com.alarmour.model.Schedule
import com.alarmour.ui.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QuickAlarmTest {
    private val now = ZonedDateTime.of(2026, 12, 25, 23, 40, 17, 0, ZoneId.of("Asia/Kolkata"))

    @Test fun pressesAddUp() {
        val total = listOf(10, 10, 10, 5).fold(0, QuickAlarm::add)
        assertEquals(35, total)
        assertEquals(QuickAlarm.MAX_MINUTES, QuickAlarm.add(QuickAlarm.MAX_MINUTES, 10))
    }

    @Test fun ringsExactlyThatLongFromNowEvenPastMidnight() {
        val a = QuickAlarm.create(1, 35, now)
        assertEquals(now.plusMinutes(35), Schedule.nextTrigger(a, now))
        assertEquals(0 to 15, a.hour to a.minute)
    }

    @Test fun survivesStorage() {
        val state = AlarmState(listOf(QuickAlarm.create(1, 35, now), Alarm(2, 6, 0)))
        assertEquals(state, AlarmCodec.decode(AlarmCodec.encode(state)))
    }

    @Test fun listedOnlyAsQuickAlarm() {
        val state = AlarmState(listOf(QuickAlarm.create(1, 35, now), QuickAlarm.create(2, 5, now), Alarm(3, 6, 0)))
        assertEquals(listOf(2, 1), state.quickAlarms().map { it.id })
        assertEquals(listOf(3), state.alarmsInGroup(null).map { it.id })
    }

    @Test fun finishedOnesAreClearedButNotRingingOrFreshlyDueOnes() {
        val quick = QuickAlarm.create(1, 5, now)
        val due = quick.quickAt!!
        fun finished(a: Alarm, at: Long, ringing: Int = -1) =
            QuickAlarm.finished(AlarmState(listOf(a, Alarm(9, 6, 0, enabled = false))), at, 120_000, ringing).map { it.id }
        assertTrue(finished(quick, due - 1).isEmpty())
        assertTrue("just due: still rings", finished(quick, due + 60_000).isEmpty())
        assertEquals("hours late: don't ring", listOf(1), finished(quick, due + 7_200_000))
        assertEquals("already rung", listOf(1), finished(quick.copy(enabled = false), due))
        assertTrue("ringing now", finished(quick.copy(enabled = false), due, ringing = 1).isEmpty())
    }

    @Test fun durationText() {
        assertEquals(listOf("0 min", "35 min", "1 h", "1 h 5 min"), listOf(0, 35, 60, 65).map(Format::duration))
    }
}
