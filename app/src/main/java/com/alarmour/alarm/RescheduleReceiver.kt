package com.alarmour.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.alarmour.data.AlarmStore

/**
 * AlarmManager forgets everything on reboot, and a wall-clock change can make an armed
 * time wrong. Re-arm from stored state on each of those events.
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED ->
                AlarmScheduler.repair(context, AlarmStore.load(context), intent.action!!.substringAfterLast('.'))
            // Overdue alarms are still on their way after a clock change: don't call them missed.
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> AlarmScheduler.rearmAll(context, AlarmStore.load(context))
        }
    }
}
