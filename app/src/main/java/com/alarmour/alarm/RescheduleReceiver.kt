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
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> AlarmScheduler.rescheduleAll(context, AlarmStore.load(context))
        }
    }
}
