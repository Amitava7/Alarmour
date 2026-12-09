package com.alarmour

import com.alarmour.data.AlarmCodec
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmGroup
import com.alarmour.model.AlarmState
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlarmCodecTest {
    @Test fun roundTrip() {
        val state = AlarmState(
            alarms = listOf(
                Alarm(1, 6, 30, "Gym \"early\"", 0b0011111, true, 2, DismissMode.SEQUENCE, Difficulty.HARD),
                Alarm(2, 23, 59, "", 0, false, null, DismissMode.MATH, Difficulty.EASY, mathProblems = 7, volume = 30),
            ),
            groups = listOf(AlarmGroup(2, "Weekdays", enabled = false)),
        )
        assertEquals(state, AlarmCodec.decode(AlarmCodec.encode(state)))
    }

    @Test fun emptyAndCorruptInputGiveEmptyState() {
        assertEquals(AlarmState(), AlarmCodec.decode(null))
        assertEquals(AlarmState(), AlarmCodec.decode(""))
        assertEquals(AlarmState(), AlarmCodec.decode("{not json"))
    }

    @Test fun unknownValuesFallBackToDefaults() {
        val json = """{"alarms":[{"id":1,"hour":30,"minute":-5,"mode":"LASER","difficulty":"?","group":99,"days":255}]}"""
        val a = AlarmCodec.decode(json).alarm(1)!!
        assertEquals(23, a.hour)
        assertEquals(0, a.minute)
        assertEquals(DismissMode.BASIC, a.mode)
        assertEquals(Difficulty.MEDIUM, a.difficulty)
        assertNull(a.groupId) // group 99 doesn't exist
        assertEquals(0x7F, a.days)
    }

    @Test fun alarmsSavedBeforeProblemCountKeepTheirOldCount() {
        // v0.1.1 stored no "problems"; its count came from difficulty (1 / 2 / 3).
        val json = """{"alarms":[
            {"id":1,"hour":6,"minute":0,"mode":"MATH","difficulty":"EASY"},
            {"id":2,"hour":6,"minute":0,"mode":"MATH","difficulty":"MEDIUM"},
            {"id":3,"hour":6,"minute":0,"mode":"MATH","difficulty":"HARD"}]}"""
        val state = AlarmCodec.decode(json)
        assertEquals(listOf(1, 2, 3), state.alarms.map { it.mathProblems })
    }

    @Test fun problemCountIsClampedToRange() {
        val json = """{"alarms":[
            {"id":1,"hour":6,"minute":0,"mode":"MATH","problems":0},
            {"id":2,"hour":6,"minute":0,"mode":"MATH","problems":99}]}"""
        val state = AlarmCodec.decode(json)
        assertEquals(listOf(Alarm.MIN_MATH_PROBLEMS, Alarm.MAX_MATH_PROBLEMS), state.alarms.map { it.mathProblems })
    }

    @Test fun volumeDefaultsAndIsClamped() {
        val json = """{"alarms":[
            {"id":1,"hour":6,"minute":0},
            {"id":2,"hour":6,"minute":0,"volume":0},
            {"id":3,"hour":6,"minute":0,"volume":250}]}"""
        val state = AlarmCodec.decode(json)
        assertEquals(listOf(Alarm.DEFAULT_VOLUME, Alarm.MIN_VOLUME, Alarm.MAX_VOLUME), state.alarms.map { it.volume })
    }
}
