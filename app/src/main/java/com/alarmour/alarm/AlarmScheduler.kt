package com.alarmour.alarm

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.alarmour.model.Alarm
import com.alarmour.data.AlarmStore
import com.alarmour.model.AlarmState
import com.alarmour.model.QuickAlarm
import com.alarmour.model.Schedule
import com.alarmour.ui.MainActivity
import java.time.ZonedDateTime

/**
 * Arms alarms with [AlarmManager.setAlarmClock]. That is the one API that fires exactly
 * on time through Doze and app standby without the app keeping anything running: no
 * service, no wake lock, no polling. Between alarms the app uses no battery at all.
 */
object AlarmScheduler {
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_SNOOZE = "snooze"
    private const val SNOOZE_REQUEST_OFFSET = 1_000_000
    const val SNOOZE_MINUTES = 10L

    private fun alarmManager(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun fireIntent(context: Context, alarmId: Int, snooze: Boolean): PendingIntent =
        fireIntent(context, alarmId, snooze, PendingIntent.FLAG_UPDATE_CURRENT)!!

    private fun fireIntent(context: Context, alarmId: Int, snooze: Boolean, flag: Int): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_FIRE)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_SNOOZE, snooze)
        val requestCode = if (snooze) alarmId + SNOOZE_REQUEST_OFFSET else alarmId
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            flag or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Tapping the status-bar alarm icon opens the app. */
    private fun showIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    // USE_EXACT_ALARM (held by alarm-clock apps, API 33+) covers setAlarmClock; lint only knows SCHEDULE_EXACT_ALARM.
    @SuppressLint("MissingPermission")
    private fun arm(context: Context, alarmId: Int, atMillis: Long, snooze: Boolean) {
        val info = AlarmManager.AlarmClockInfo(atMillis, showIntent(context))
        alarmManager(context).setAlarmClock(info, fireIntent(context, alarmId, snooze))
    }

    fun schedule(context: Context, state: AlarmState, alarm: Alarm, now: ZonedDateTime = ZonedDateTime.now()) {
        if (state.isArmed(alarm)) {
            val at = Schedule.nextTrigger(alarm, now).toInstant().toEpochMilli()
            arm(context, alarm.id, at, snooze = false)
            // Re-arming the same time (every time the app opens) isn't news.
            if (AlarmLog.armed(context)[alarm.id] != at) {
                AlarmLog.add(context, "${AlarmLog.describe(alarm)}: set for ${AlarmLog.time(at)}")
                AlarmLog.setArmed(context, alarm.id, at)
            }
        } else {
            // Off means silent: drop a pending snooze too.
            cancel(context, alarm.id)
            cancelSnooze(context, alarm.id)
        }
    }

    fun cancel(context: Context, alarmId: Int) {
        alarmManager(context).cancel(fireIntent(context, alarmId, snooze = false))
        if (alarmId in AlarmLog.armed(context)) {
            AlarmLog.add(context, "Alarm $alarmId taken off: switched off, deleted, or its group is off")
            AlarmLog.clearArmed(context, alarmId)
        }
    }

    /** False when Android has forgotten the alarm, as after a force stop. */
    fun isHeldByAndroid(context: Context, alarmId: Int): Boolean =
        fireIntent(context, alarmId, false, PendingIntent.FLAG_NO_CREATE) != null

    fun snooze(context: Context, alarmId: Int) {
        arm(context, alarmId, System.currentTimeMillis() + SNOOZE_MINUTES * 60_000, snooze = true)
    }

    fun cancelSnooze(context: Context, alarmId: Int) {
        alarmManager(context).cancel(fireIntent(context, alarmId, snooze = true))
    }

    /**
     * Hands every alarm that is on back to Android. Safe to call at any time: re-arming
     * replaces the same alarm. Alarms that are off are left alone, so the pending snooze
     * of a one-shot alarm (already switched off by ringing) survives.
     */
    fun rearmAll(context: Context, state: AlarmState) {
        val now = ZonedDateTime.now()
        state.armedAlarms().forEach { schedule(context, state, it, now) }
    }

    /**
     * Repairs alarms that are on in the app but that Android no longer holds.
     *
     * A force stop silently deletes an app's alarms, and nothing can restore them until the
     * app is opened. (Android 15+ then sends BOOT_COMPLETED; Android 14 sends nothing.) A
     * restored backup has the alarms but was never armed. Logs what it finds.
     *
     * @return the alarms that should have rung but were never delivered.
     */
    fun repair(context: Context, state: AlarmState, why: String): List<Alarm> {
        val missed = MissedAlarms.find(AlarmLog.armed(context), System.currentTimeMillis())
        missed.forEach { (id, at) ->
            AlarmLog.add(context, "MISSED: alarm $id was due ${AlarmLog.time(at)} but Android never delivered it")
        }
        val lost = state.armedAlarms().filterNot { isHeldByAndroid(context, it.id) }
        if (lost.isNotEmpty()) {
            // A restart always clears alarms; at any other time something stopped the app.
            val restarted = SystemClock.elapsedRealtime() < 10 * 60_000L
            AlarmLog.add(
                context,
                if (restarted) "Phone restarted: ${lost.size} alarm(s) set again"
                else "Android had dropped ${lost.size} alarm(s) that were on ($why). Set again",
            )
        }
        if (missed.isNotEmpty() || lost.isNotEmpty()) {
            AlarmLog.add(context, AlarmLog.lastStops(context))
            AlarmLog.add(context, AlarmLog.conditions(context))
        }
        missed.keys.forEach { AlarmLog.clearArmed(context, it) }
        // Don't ring a quick alarm hours late; it is reported as missed instead.
        val finished = QuickAlarm.finished(state, System.currentTimeMillis(), MissedAlarms.GRACE_MS, RingService.ringingAlarmId)
        val current = if (finished.isEmpty()) state else {
            finished.forEach { cancel(context, it.id) }
            AlarmStore.update(context) { s -> finished.fold(s) { acc, a -> acc.removeAlarm(a.id) } }
        }
        rearmAll(context, current)
        return missed.keys.mapNotNull(state::alarm)
    }
}
