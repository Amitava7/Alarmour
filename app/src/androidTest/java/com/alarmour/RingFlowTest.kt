package com.alarmour

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.alarmour.alarm.AlarmLog
import com.alarmour.alarm.AlarmReceiver
import com.alarmour.alarm.AlarmScheduler
import com.alarmour.alarm.RingService
import com.alarmour.alarm.streamIndexFor
import com.alarmour.data.AlarmStore
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmGroup
import com.alarmour.model.AlarmState
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import com.alarmour.model.Schedule
import com.alarmour.ui.MainActivity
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
        return Alarm(id, t.hour, t.minute, label = "E2E", groupId = groupId, mode = DismissMode.MATH, difficulty = Difficulty.EASY, mathProblems = 2, volume = 30)
    }

    @Test fun groupSwitchArmsAndDisarmsTheSystemAlarm() {
        val group = AlarmGroup(1, "Test group")
        val alarm = soonAlarm(1, groupId = 1)
        var state = AlarmStore.update(context) { AlarmState(listOf(alarm), listOf(group)) }
        AlarmScheduler.rearmAll(context, state)
        val expected = Schedule.nextTrigger(alarm, ZonedDateTime.now()).toInstant().toEpochMilli()
        assertEquals(expected, alarmManager.nextAlarmClock?.triggerTime)

        state = AlarmStore.update(context) { it.setGroupEnabled(1, false) }
        state.alarmsInGroup(1).forEach { AlarmScheduler.schedule(context, state, it) }
        assertNull(alarmManager.nextAlarmClock)

        state = AlarmStore.update(context) { it.setGroupEnabled(1, true) }
        state.alarmsInGroup(1).forEach { AlarmScheduler.schedule(context, state, it) }
        assertEquals(expected, alarmManager.nextAlarmClock?.triggerTime)
    }

    private fun tap(id: String) {
        val button = device.wait(Until.findObject(By.res(context.packageName, id)), 10_000)
        assertNotNull("no $id on screen", button)
        button.click()
    }

    private fun screenshot(name: String) {
        device.waitForIdle()
        device.executeShellCommand("screencap -p /data/local/tmp/alarmour-$name.png")
    }

    private fun startQuickAlarm(vararg presses: String, expected: String) {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        tap("quick_alarm")
        presses.forEach(::tap)
        assertNotNull("total should be $expected", device.wait(Until.findObject(By.res(context.packageName, "quick_total").text(expected)), 5_000))
        screenshot("quick-dialog")
        device.findObject(By.res("android", "button1")).click()
        assertNotNull("countdown not listed", device.wait(Until.findObject(By.res(context.packageName, "quick_countdown")), 5_000))
        screenshot("quick-list")
    }

    @Test fun quickAlarmButtonsAddUpAndCancelWorks() {
        AlarmStore.save(context, AlarmState(listOf(Alarm(1, 6, 30, "Gym", 0x1F, enabled = false, groupId = 1)), listOf(AlarmGroup(1, "Mornings"))))
        startQuickAlarm("plus_10", "plus_10", "plus_10", "plus_5", expected = "35 min")
        val left = alarmManager.nextAlarmClock!!.triggerTime - System.currentTimeMillis()
        assertTrue("35 minutes from now, got ${left / 1000} s", left in 34 * 60_000L..35 * 60_000L)

        tap("quick_cancel")
        assertTrue(device.wait(Until.gone(By.res(context.packageName, "quick_countdown")), 5_000))
        assertNull(alarmManager.nextAlarmClock)
        assertEquals(listOf(1), AlarmStore.load(context).alarms.map { it.id })
        screenshot("list")

        tap("add_alarm")
        assertNotNull(device.wait(Until.findObject(By.res(context.packageName, "save")), 5_000))
        screenshot("edit")
    }

    @Test fun quickAlarmRingsSnoozesAndIsGoneAfterDismiss() {
        startQuickAlarm("plus_1", expected = "1 min")
        val id = AlarmStore.load(context).quickAlarms().single().id
        fun ring() {
            val deadline = System.currentTimeMillis() + 90_000
            while (RingService.ringingAlarmId != id && System.currentTimeMillis() < deadline) Thread.sleep(300)
            assertEquals("quick alarm did not ring", id, RingService.ringingAlarmId)
            context.startActivity(RingActivity.intent(context, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        fun stopped() {
            val deadline = System.currentTimeMillis() + 10_000
            while (RingService.ringingAlarmId != -1 && System.currentTimeMillis() < deadline) Thread.sleep(200)
            assertEquals(-1, RingService.ringingAlarmId)
        }
        ring()
        Thread.sleep(4_000) // past the 3-second sound check
        tap("snooze")
        stopped()
        val snoozed = AlarmStore.load(context).quickAlarms().single()
        val left = alarmManager.nextAlarmClock!!.triggerTime - System.currentTimeMillis()
        assertTrue("snoozes 10 minutes, got ${left / 1000} s", left in 9 * 60_000L..10 * 60_000L)

        // Bring the snoozed alarm forward instead of waiting ten minutes.
        val soon = AlarmStore.update(context) { it.upsert(snoozed.copy(quickAt = System.currentTimeMillis() + 5_000)) }
        AlarmScheduler.schedule(context, soon, soon.alarm(id)!!)
        ring()
        tap("dismiss")
        stopped()
        assertNull("used up after dismiss", AlarmStore.load(context).alarm(id))

        // The log tells the whole story, in order.
        val log = AlarmLog.text(context).lines().reversed().joinToString("\n")
        val story = listOf(
            "Alarm $id .* quick, BASIC, volume 80%: set for", "Android delivered alarm $id", "Alarm $id ringing",
            "Sound check: .*playing yes", "Alarm $id stopped: snoozed", "Android delivered alarm $id", "Alarm $id stopped: turned off",
        )
        assertTrue("missing from the log:\n$log", Regex(story.joinToString("[\\s\\S]*")).containsMatchIn(log))
    }

    @Test fun alarmHistoryCanBeCopiedForDebugging() {
        val state = AlarmStore.update(context) { AlarmState(listOf(Alarm(1, 6, 30, "Secret label", 0x1F))) }
        AlarmScheduler.rearmAll(context, state)
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val menu = device.wait(Until.findObject(By.desc("More options")), 10_000)
        assertNotNull("no menu", menu)
        menu.click()
        device.wait(Until.findObject(By.text("Alarm history")), 5_000).click()
        assertNotNull("report not shown", device.wait(Until.findObject(By.textContains("held by Android")), 5_000))
        screenshot("history")
        val report = AlarmLog.report(context, state)
        assertTrue(report, report.contains("Alarm 1 06:30 Mon Tue Wed Thu Fri, BASIC, volume 80%, on, next") && !report.contains("NOT HELD"))
        assertFalse("labels stay private", report.contains("Secret label"))
        device.findObject(By.res("android", "button1")).click() // Copy
        assertTrue(device.wait(Until.gone(By.textContains("held by Android")), 5_000))
    }

    /** What a force stop leaves behind: alarms on in the app, nothing held by Android. */
    @Test fun openingTheAppSetsAlarmsAgainThatAndroidDropped() {
        val alarms = (1..3).map { Alarm(it, 6, it * 10, days = 0x7F, groupId = 1) }
        val state = AlarmStore.update(context) { AlarmState(alarms, listOf(AlarmGroup(1, "Mornings"))) }
        AlarmScheduler.rearmAll(context, state)
        alarms.forEach { a ->
            val pending = PendingIntent.getBroadcast(
                context, a.id, Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )!!
            alarmManager.cancel(pending)
            pending.cancel()
        }
        assertNull(alarmManager.nextAlarmClock)

        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val deadline = System.currentTimeMillis() + 15_000
        while (alarmManager.nextAlarmClock == null && System.currentTimeMillis() < deadline) Thread.sleep(200)
        val first = alarms.minOf { Schedule.nextTrigger(it, ZonedDateTime.now()).toInstant().toEpochMilli() }
        assertEquals(first, alarmManager.nextAlarmClock?.triggerTime)
        assertTrue(AlarmLog.text(context).contains("3 alarm(s)"))
    }

    @Test fun alarmFiresPausesWhileSolvingAndStopsAfterItsProblems() {
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_ALARM
        audio.setStreamVolume(stream, audio.getStreamMaxVolume(stream), 0)
        val userVolume = audio.getStreamVolume(stream)
        val alarm = soonAlarm(7)
        val state = AlarmStore.update(context) { it.upsert(alarm) }
        AlarmScheduler.schedule(context, state, alarm)
        assertNotNull(alarmManager.nextAlarmClock)

        // Wait for AlarmManager to deliver it and the ringing service to start.
        val deadline = System.currentTimeMillis() + 150_000
        while (RingService.ringingAlarmId != 7 && System.currentTimeMillis() < deadline) Thread.sleep(500)
        assertEquals("alarm did not ring", 7, RingService.ringingAlarmId)
        assertFalse("must ring before any interaction", RingService.paused)
        // The service announces the ringing just before the sound starts: give it a moment.
        val wanted = streamIndexFor(30, audio.getStreamMinVolume(stream), audio.getStreamMaxVolume(stream))
        val volumeDeadline = System.currentTimeMillis() + 5_000
        while (audio.getStreamVolume(stream) != wanted && System.currentTimeMillis() < volumeDeadline) Thread.sleep(100)
        assertEquals("rings at the alarm's own volume", wanted, audio.getStreamVolume(stream))
        // One-shot alarms switch themselves off once they ring.
        assertFalse(AlarmStore.load(context).alarm(7)!!.enabled)

        // Bring up the challenge (as tapping the notification would) and solve it.
        context.startActivity(RingActivity.intent(context, 7).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val problem = device.wait(Until.findObject(By.res(context.packageName, "math_problem")), 10_000)
        assertNotNull("challenge screen did not open", problem)
        Thread.sleep(1_000)
        assertFalse("opening the challenge alone must not silence it", RingService.paused)

        // Back must not escape the challenge (it does count as an interaction).
        device.pressBack()
        assertEquals(7, RingService.ringingAlarmId)

        // The alarm asks for 2 problems: after the first, it must still be ringing.
        solveOneProblem(expectedProgress = "Problem 1 of 2")
        Thread.sleep(1_500)
        assertEquals("stopped after 1 of 2 problems", 7, RingService.ringingAlarmId)
        assertTrue("sound must pause while solving", RingService.paused)

        // 30 s without touching anything: it must ring again.
        val loudDeadline = System.currentTimeMillis() + 40_000
        while (RingService.paused && System.currentTimeMillis() < loudDeadline) Thread.sleep(500)
        assertFalse("sound did not come back after 30 s idle", RingService.paused)

        solveOneProblem(expectedProgress = "Problem 2 of 2")

        val stopDeadline = System.currentTimeMillis() + 10_000
        while (RingService.ringingAlarmId != -1 && System.currentTimeMillis() < stopDeadline) Thread.sleep(200)
        assertEquals("ringing did not stop after solving", -1, RingService.ringingAlarmId)
        assertTrue(device.wait(Until.gone(By.res(context.packageName, "math_problem")), 5_000))
        assertEquals("the phone's alarm volume must be restored", userVolume, audio.getStreamVolume(stream))
    }

    private fun solveOneProblem(expectedProgress: String) {
        assertNotNull(
            "expected \"$expectedProgress\"",
            device.wait(Until.findObject(By.res(context.packageName, "math_progress").text(expectedProgress)), 5_000),
        )
        val text = device.findObject(By.res(context.packageName, "math_problem")).text
        val (a, b) = Regex("""(\d+) \+ (\d+)""").find(text)!!.destructured
        device.findObject(By.res(context.packageName, "math_answer")).text = (a.toInt() + b.toInt()).toString()
        device.findObject(By.res(context.packageName, "math_submit")).click()
    }
}
