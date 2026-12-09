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
                Alarm(2, 23, 59, "", 0, false, null, DismissMode.MATH, Difficulty.EASY),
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
}
