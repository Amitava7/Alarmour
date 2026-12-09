package com.alarmour

import com.alarmour.model.Alarm
import com.alarmour.model.AlarmGroup
import com.alarmour.model.AlarmState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmStateTest {
    private val morning = AlarmGroup(1, "Mornings")
    private val state = AlarmState(
        alarms = listOf(
            Alarm(1, 6, 0, groupId = 1),
            Alarm(2, 6, 10, groupId = 1, enabled = false),
            Alarm(3, 6, 20, groupId = 1),
            Alarm(4, 9, 0),
        ),
        groups = listOf(morning),
    )

    @Test fun groupOffSilencesAllItsAlarms() {
        val off = state.setGroupEnabled(1, false)
        assertEquals(listOf(4), off.armedAlarms().map { it.id })
    }

    @Test fun groupBackOnRestoresIndividualSwitches() {
        val back = state.setGroupEnabled(1, false).setGroupEnabled(1, true)
        assertEquals(listOf(1, 3, 4), back.armedAlarms().map { it.id })
        assertFalse(back.alarm(2)!!.enabled)
    }

    @Test fun groupOnWithEveryAlarmOffTurnsThemAllOn() {
        val allOff = AlarmState(
            alarms = state.alarms.map { if (it.groupId == 1) it.copy(enabled = false) else it },
            groups = listOf(morning.copy(enabled = false)),
        )
        val on = allOff.setGroupEnabled(1, true)
        assertEquals(listOf(1, 2, 3, 4), on.armedAlarms().map { it.id })
    }

    @Test fun ungroupedAlarmFollowsOnlyItsOwnSwitch() {
        assertTrue(state.isArmed(state.alarm(4)!!))
        assertFalse(state.upsert(state.alarm(4)!!.copy(enabled = false)).isArmed(state.alarm(4)!!.copy(enabled = false)))
    }

    @Test fun deletingGroupKeepsAlarmsUngrouped() {
        val gone = state.setGroupEnabled(1, false).removeGroup(1)
        assertTrue(gone.groups.isEmpty())
        assertEquals(4, gone.alarms.size)
        assertTrue(gone.alarms.all { it.groupId == null })
        // Without the group gate, each alarm's own switch applies again.
        assertEquals(listOf(1, 3, 4), gone.armedAlarms().map { it.id })
    }

    @Test fun alarmsInGroupAreSortedByTime() {
        val shuffled = state.copy(alarms = state.alarms.reversed())
        assertEquals(listOf(1, 2, 3), shuffled.alarmsInGroup(1).map { it.id })
        assertEquals(listOf(4), shuffled.alarmsInGroup(null).map { it.id })
    }

    @Test fun idsAndUpsert() {
        assertEquals(5, state.nextId())
        assertEquals(2, state.nextGroupId())
        val edited = state.upsert(state.alarm(4)!!.copy(hour = 10))
        assertEquals(10, edited.alarm(4)!!.hour)
        assertEquals(4, edited.alarms.size)
        assertNull(edited.removeAlarm(4).alarm(4))
        assertEquals(1, AlarmState().nextId())
    }
}
