package com.alarmour

import com.alarmour.alarm.AlarmLog
import com.alarmour.alarm.MissedAlarms
import com.alarmour.alarm.QuietWindow
import com.alarmour.alarm.streamIndexFor
import com.alarmour.model.Alarm
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingBehaviourTest {
    @Test fun ringsUntilFirstInteraction() {
        val q = QuietWindow()
        assertFalse(q.isQuiet(0))
        assertEquals(0, q.msUntilLoud(123_456))
    }

    @Test fun interactionSilencesFor30Seconds() {
        val q = QuietWindow()
        q.interact(1_000)
        assertTrue(q.isQuiet(1_000))
        assertTrue(q.isQuiet(30_999))
        assertEquals(1, q.msUntilLoud(30_999))
        assertFalse("loud again after 30 s idle", q.isQuiet(31_000))
    }

    @Test fun eachInteractionRestartsTheWindow() {
        val q = QuietWindow()
        q.interact(0)
        q.interact(25_000)
        assertTrue(q.isQuiet(50_000))
        assertEquals(5_000, q.msUntilLoud(50_000))
        assertFalse(q.isQuiet(55_000))
    }

    @Test fun leavingTheScreenRingsAtOnce() {
        val q = QuietWindow()
        q.interact(0)
        q.end()
        assertFalse(q.isQuiet(1))
    }

    @Test fun undeliveredAlarmsAreFoundAfterAGracePeriod() {
        val due = 1_000_000L
        val armed = mapOf(1 to due, 2 to due + 86_400_000)
        assertTrue("may still be arriving", MissedAlarms.find(armed, due + MissedAlarms.GRACE_MS).isEmpty())
        assertEquals(mapOf(1 to due), MissedAlarms.find(armed, due + MissedAlarms.GRACE_MS + 1))
        assertTrue(MissedAlarms.find(emptyMap(), due).isEmpty())
    }

    @Test fun logDescribesAnAlarmWithoutItsPrivateLabel() {
        val a = Alarm(3, 6, 5, "Doctor", days = 0b0000011, mode = DismissMode.MATH, difficulty = Difficulty.HARD, mathProblems = 2, volume = 70)
        assertEquals("Alarm 3 06:05 Mon Tue, MATH HARD x2, volume 70%", AlarmLog.describe(a))
        assertEquals("Alarm 3 06:05 once, BASIC, volume 70%", AlarmLog.describe(a.copy(days = 0, mode = DismissMode.BASIC)))
    }

    @Test fun volumePercentMapsOntoStreamSteps() {
        assertEquals(7, streamIndexFor(100, 1, 7))
        assertEquals(4, streamIndexFor(50, 1, 7))
        assertEquals(8, streamIndexFor(50, 0, 15))
        assertEquals(2, streamIndexFor(10, 0, 15))
        // Never silent: at least the first audible step.
        assertEquals(1, streamIndexFor(0, 0, 15))
        assertEquals(2, streamIndexFor(10, 1, 7))
    }
}
