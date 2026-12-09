package com.alarmour.data

import android.annotation.SuppressLint
import android.content.Context
import com.alarmour.model.AlarmState

/**
 * Persists [AlarmState] as one JSON string in device-protected storage, so alarms can
 * be read and re-armed after a reboot even before the phone is first unlocked.
 */
object AlarmStore {
    private const val PREFS = "alarmour"
    private const val KEY = "state"

    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun load(context: Context): AlarmState = AlarmCodec.decode(prefs(context).getString(KEY, null))

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun save(context: Context, state: AlarmState) {
        // commit(): state must be on disk before an alarm is armed from it.
        prefs(context).edit().putString(KEY, AlarmCodec.encode(state)).commit()
    }

    /** Load, transform, save, and return the new state in one synchronised step. */
    @Synchronized
    fun update(context: Context, change: (AlarmState) -> AlarmState): AlarmState {
        val next = change(load(context))
        save(context, next)
        return next
    }
}
