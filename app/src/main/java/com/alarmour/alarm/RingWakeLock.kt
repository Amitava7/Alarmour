package com.alarmour.alarm

import android.content.Context
import android.os.PowerManager

/** Keeps the CPU awake from the moment an alarm is delivered until it stops ringing. */
object RingWakeLock {
    const val HANDOVER_MS = 60_000L
    private var lock: PowerManager.WakeLock? = null

    /** Always time-limited, so a bug can never drain the battery. Calling again extends it. */
    @Synchronized
    fun acquire(context: Context, timeoutMs: Long) {
        val l = lock ?: context.applicationContext.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmour:ring")
            .apply { setReferenceCounted(false) }
            .also { lock = it }
        l.acquire(timeoutMs)
    }

    @Synchronized
    fun release() {
        lock?.let { if (it.isHeld) it.release() }
    }
}
