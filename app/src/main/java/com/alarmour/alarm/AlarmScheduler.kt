package com.alarmour.alarm

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmState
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

    private fun fireIntent(context: Context, alarmId: Int, snooze: Boolean): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_FIRE)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_SNOOZE, snooze)
        val requestCode = if (snooze) alarmId + SNOOZE_REQUEST_OFFSET else alarmId
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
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
            arm(context, alarm.id, Schedule.nextTrigger(alarm, now).toInstant().toEpochMilli(), snooze = false)
        } else {
            // Off means silent: drop a pending snooze too.
            cancel(context, alarm.id)
            cancelSnooze(context, alarm.id)
        }
    }

    fun cancel(context: Context, alarmId: Int) {
        alarmManager(context).cancel(fireIntent(context, alarmId, snooze = false))
    }

    fun snooze(context: Context, alarmId: Int) {
        arm(context, alarmId, System.currentTimeMillis() + SNOOZE_MINUTES * 60_000, snooze = true)
    }

    fun cancelSnooze(context: Context, alarmId: Int) {
        alarmManager(context).cancel(fireIntent(context, alarmId, snooze = true))
    }

    /** Re-arms everything from stored state; used after boot, time or zone changes and edits. */
    fun rescheduleAll(context: Context, state: AlarmState) {
        val now = ZonedDateTime.now()
        state.alarms.forEach { schedule(context, state, it, now) }
    }
}
