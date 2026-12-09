package com.alarmour

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.alarmour.alarm.AlarmScheduler
import com.alarmour.alarm.RingService
import com.alarmour.data.AlarmStore
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmGroup
import com.alarmour.model.AlarmState
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import com.alarmour.model.Schedule
import com.alarmour.ui.RingActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime

/**
 * End to end on a real Android system: arm an alarm with AlarmManager, wait for it to
 * really fire, then solve its math challenge through the UI and check the ringing stops.
 */
@RunWith(AndroidJUnit4::class)
class RingFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    @Before fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        device.wakeUp()
        clear()
    }

    @After fun tearDown() {
        if (RingService.ringingAlarmId != -1) RingService.dismiss(context)
        clear()
    }

    private fun clear() {
        AlarmStore.load(context).alarms.forEach {
            AlarmScheduler.cancel(context, it.id)
            AlarmScheduler.cancelSnooze(context, it.id)
        }
        AlarmStore.save(context, AlarmState())
    }

    /** An alarm at the next whole minute that is at least 15 s away. */
    private fun soonAlarm(id: Int, groupId: Int? = null): Alarm {
        val t = ZonedDateTime.now().plusSeconds(15).plusMinutes(1)
        return Alarm(id, t.hour, t.minute, label = "E2E", groupId = groupId, mode = DismissMode.MATH, difficulty = Difficulty.EASY)
    }

    @Test fun groupSwitchArmsAndDisarmsTheSystemAlarm() {
        val group = AlarmGroup(1, "Test group")
        val alarm = soonAlarm(1, groupId = 1)
        var state = AlarmStore.update(context) { AlarmState(listOf(alarm), listOf(group)) }
        AlarmScheduler.rescheduleAll(context, state)
        val expected = Schedule.nextTrigger(alarm, ZonedDateTime.now()).toInstant().toEpochMilli()
        assertEquals(expected, alarmManager.nextAlarmClock?.triggerTime)

        state = AlarmStore.update(context) { it.setGroupEnabled(1, false) }
        state.alarmsInGroup(1).forEach { AlarmScheduler.schedule(context, state, it) }
        assertNull(alarmManager.nextAlarmClock)

        state = AlarmStore.update(context) { it.setGroupEnabled(1, true) }
        state.alarmsInGroup(1).forEach { AlarmScheduler.schedule(context, state, it) }
        assertEquals(expected, alarmManager.nextAlarmClock?.triggerTime)
    }

    @Test fun alarmFiresAndMathChallengeStopsIt() {
        val alarm = soonAlarm(7)
        val state = AlarmStore.update(context) { it.upsert(alarm) }
        AlarmScheduler.schedule(context, state, alarm)
        assertNotNull(alarmManager.nextAlarmClock)

        // Wait for AlarmManager to deliver it and the ringing service to start.
        val deadline = System.currentTimeMillis() + 150_000
        while (RingService.ringingAlarmId != 7 && System.currentTimeMillis() < deadline) Thread.sleep(500)
        assertEquals("alarm did not ring", 7, RingService.ringingAlarmId)
        // One-shot alarms switch themselves off once they ring.
        assertFalse(AlarmStore.load(context).alarm(7)!!.enabled)

        // Bring up the challenge (as tapping the notification would) and solve it.
        context.startActivity(RingActivity.intent(context, 7).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val problem = device.wait(Until.findObject(By.res(context.packageName, "math_problem")), 10_000)
        assertNotNull("challenge screen did not open", problem)

        // Back must not escape the challenge.
        device.pressBack()
        assertEquals(7, RingService.ringingAlarmId)

        val text = device.wait(Until.findObject(By.res(context.packageName, "math_problem")), 5_000).text
        val (a, b) = Regex("""(\d+) \+ (\d+)""").find(text)!!.destructured
        device.findObject(By.res(context.packageName, "math_answer")).text = (a.toInt() + b.toInt()).toString()
        device.findObject(By.res(context.packageName, "math_submit")).click()

        val stopDeadline = System.currentTimeMillis() + 10_000
        while (RingService.ringingAlarmId != -1 && System.currentTimeMillis() < stopDeadline) Thread.sleep(200)
        assertEquals("ringing did not stop after solving", -1, RingService.ringingAlarmId)
        assertTrue(device.wait(Until.gone(By.res(context.packageName, "math_problem")), 5_000))
    }
}
