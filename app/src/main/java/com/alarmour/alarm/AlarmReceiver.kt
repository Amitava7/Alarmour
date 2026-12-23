package com.alarmour.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.alarmour.data.AlarmStore

/** Receives the exact alarm, updates the schedule, and starts the ringing service. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val snooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_SNOOZE, false)
        // AlarmManager keeps the phone awake only until this method returns; hold it awake
        // ourselves until the ringing service has taken over, or it may ring late or not at all.
        RingWakeLock.acquire(context, RingWakeLock.HANDOVER_MS)
        AlarmLog.add(context, "Android delivered alarm $id${if (snooze) " (snooze)" else ""}")
        if (!snooze) AlarmLog.clearArmed(context, id)
        val state = AlarmStore.load(context)
        val alarm = state.alarm(id)
        if (alarm == null) {
            AlarmLog.add(context, "Alarm $id no longer exists: not ringing")
            RingWakeLock.release()
            return
        }
        // Switched off (or its group was) since it was armed: stay silent. A snooze of a
        // one-shot alarm still rings; switching it off cancels the snooze instead.
        if (!snooze && !state.isArmed(alarm)) {
            AlarmLog.add(context, "Alarm $id or its group is off: not ringing")
            RingWakeLock.release()
            return
        }

        if (!snooze) {
            if (alarm.repeats) {
                AlarmScheduler.schedule(context, state, alarm)
            } else {
                // One-shot alarms switch themselves off once they ring.
                AlarmStore.update(context) { it.upsert(alarm.copy(enabled = false)) }
            }
        }
        // setAlarmClock() alarms are allowed to start a foreground service from the background.
        try {
            context.startForegroundService(RingService.startIntent(context, id))
        } catch (e: RuntimeException) {
            AlarmLog.add(context, "Alarm $id could not start ringing: $e")
            throw e
        }
    }

    companion object {
        const val ACTION_FIRE = "com.alarmour.FIRE"
    }
}
