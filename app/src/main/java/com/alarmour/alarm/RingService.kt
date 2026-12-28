package com.alarmour.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.alarmour.R
import com.alarmour.data.AlarmStore
import com.alarmour.model.DismissMode
import com.alarmour.model.QuickAlarm
import com.alarmour.ui.RingActivity
import java.time.ZonedDateTime

/**
 * Plays the alarm sound and vibration while an alarm rings, and owns the full-screen
 * notification that brings up [RingActivity]. It lives only while ringing; leaving the
 * challenge screen does not stop it, only solving the challenge (or snoozing a basic
 * alarm) does.
 *
 * While the user works on a challenge the sound pauses; after [QuietWindow.IDLE_MS]
 * without a tap it comes back. It gives up after [MAX_RING_MS] of ringing without anyone
 * working on it, so a phone left alone does not drain.
 */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { onTimeout() }
    private val resumeSound = Runnable { updateQuiet() }
    private val soundCheck = Runnable { sound?.takeIf { !paused }?.let { AlarmLog.add(this, "Sound check: ${it.check()}") } }
    private val quiet = QuietWindow()
    private var sound: AlarmSound? = null
    private var alarmId = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START && alarmId == -1) {
            // A late message for a ringing that already ended.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_START -> start(intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1))
            ACTION_DISMISS -> stopRinging("turned off")
            ACTION_SNOOZE -> {
                snooze()
                stopRinging("snoozed for ${AlarmScheduler.SNOOZE_MINUTES} minutes")
            }
            ACTION_INTERACT -> {
                quiet.interact(SystemClock.elapsedRealtime())
                updateQuiet()
            }
            ACTION_LEFT_SCREEN -> {
                quiet.end()
                updateQuiet()
            }
        }
        return START_NOT_STICKY
    }

    private fun start(id: Int) {
        val alarm = AlarmStore.load(this).alarm(id)
        if (alarm == null) {
            if (alarmId == -1) {
                RingWakeLock.release()
                stopSelf()
            }
            return
        }
        // A new alarm while one rings replaces it.
        sound?.release()
        handler.removeCallbacks(resumeSound)
        quiet.end()
        alarmId = id
        ringingAlarmId = id
        AlarmScheduler.cancelSnooze(this, id)
        RingWakeLock.acquire(this, MAX_RING_MS + RingWakeLock.HANDOVER_MS)

        createChannel(this)
        startForeground(
            NOTIFICATION_ID,
            buildNotification(alarm.label, alarm.mode),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        sound = AlarmSound(this, alarm.volume).also { it.start() }
        AlarmLog.add(this, "Alarm $id ringing (${sound?.source}). ${AlarmLog.conditions(this)}")
        paused = false
        handler.removeCallbacks(soundCheck)
        handler.postDelayed(soundCheck, 3_000)
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MS)
        // When the screen is on, a full-screen intent only shows a heads-up; open the challenge anyway.
        runCatching { startActivity(RingActivity.intent(this, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun snooze() {
        val id = alarmId
        if (AlarmStore.load(this).alarm(id)?.isQuick != true) {
            AlarmScheduler.snooze(this, id)
            return
        }
        // A quick alarm simply counts down again, so it shows in the list and can be cancelled there.
        val at = ZonedDateTime.now().plusMinutes(AlarmScheduler.SNOOZE_MINUTES)
        val state = AlarmStore.update(this) { s -> s.alarm(id)?.let { s.upsert(QuickAlarm.ringAt(it, at)) } ?: s }
        state.alarm(id)?.let { AlarmScheduler.schedule(this, state, it) }
    }

    /** Silence or sound the alarm according to the quiet window, and wake up when it ends. */
    private fun updateQuiet() {
        val s = sound ?: return
        handler.removeCallbacks(resumeSound)
        val wait = quiet.msUntilLoud(SystemClock.elapsedRealtime())
        if (wait > 0) {
            s.pause()
            if (!paused) AlarmLog.add(this, "Sound paused: working on the challenge")
            paused = true
            handler.postDelayed(resumeSound, wait)
        } else {
            s.resume()
            if (paused) AlarmLog.add(this, "Sound back on: no taps for 30 s, or the screen was left")
            paused = false
        }
    }

    private fun onTimeout() {
        // Someone is still working on the challenge: give them more time.
        if (quiet.isQuiet(SystemClock.elapsedRealtime())) {
            RingWakeLock.acquire(this, QuietWindow.IDLE_MS + RingWakeLock.HANDOVER_MS)
            handler.postDelayed(timeout, QuietWindow.IDLE_MS)
        } else {
            postMissed()
            stopRinging("nobody turned it off for 30 minutes")
        }
    }

    private fun buildNotification(label: String, mode: DismissMode): Notification {
        val open = PendingIntent.getActivity(
            this, alarmId, RingActivity.intent(this, alarmId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when (mode) {
            DismissMode.BASIC -> getString(R.string.ring_tap_to_dismiss)
            DismissMode.MATH -> getString(R.string.ring_solve_math)
            DismissMode.SEQUENCE -> getString(R.string.ring_repeat_sequence)
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(label.ifBlank { getString(R.string.app_name) })
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    private fun stopRinging(how: String) {
        handler.removeCallbacksAndMessages(null)
        sound?.release()
        sound = null
        AlarmLog.add(this, "Alarm $alarmId stopped: $how")
        // A quick alarm is used up once it has been turned off (a snoozed one is on again).
        val ended = alarmId
        AlarmStore.update(this) { s -> if (s.alarm(ended)?.let { it.isQuick && !it.enabled } == true) s.removeAlarm(ended) else s }
        RingWakeLock.release()
        alarmId = -1
        ringingAlarmId = -1
        paused = false
        sendBroadcast(Intent(ACTION_STOPPED).setPackage(packageName))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun postMissed() {
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(getString(R.string.missed_title))
            .setContentText(getString(R.string.missed_text))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(MISSED_NOTIFICATION_ID, n)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        sound?.release()
        sound = null
        if (alarmId != -1) AlarmLog.add(this, "Alarm $alarmId was cut off: Android ended the ringing service")
        RingWakeLock.release()
        ringingAlarmId = -1
        paused = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.alarmour.RING_START"
        const val ACTION_DISMISS = "com.alarmour.RING_DISMISS"
        const val ACTION_SNOOZE = "com.alarmour.RING_SNOOZE"
        const val ACTION_INTERACT = "com.alarmour.RING_INTERACT"
        const val ACTION_LEFT_SCREEN = "com.alarmour.RING_LEFT_SCREEN"
        /** Broadcast within the app when ringing stops, so an open challenge screen can close. */
        const val ACTION_STOPPED = "com.alarmour.RING_STOPPED"
        private const val CHANNEL_ID = "alarms"
        private const val NOTIFICATION_ID = 1
        private const val MISSED_NOTIFICATION_ID = 2
        private const val MAX_RING_MS = 30 * 60_000L

        /** Id of the alarm ringing now, or -1. Read by the UI. */
        @Volatile
        var ringingAlarmId: Int = -1
            private set

        /** True while the sound is paused because the user is solving the challenge. */
        @Volatile
        var paused: Boolean = false
            private set

        fun startIntent(context: Context, alarmId: Int): Intent =
            Intent(context, RingService::class.java).setAction(ACTION_START)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)

        private fun send(context: Context, action: String) {
            if (ringingAlarmId == -1) return
            context.startService(Intent(context, RingService::class.java).setAction(action))
        }

        fun dismiss(context: Context) = send(context, ACTION_DISMISS)

        fun snooze(context: Context) = send(context, ACTION_SNOOZE)

        /** The user touched or typed in the challenge: pause the sound for 30 s. */
        fun interact(context: Context) = send(context, ACTION_INTERACT)

        /** The user left the challenge screen: sound again immediately. */
        fun leftScreen(context: Context) = send(context, ACTION_LEFT_SCREEN)

        fun createChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID, context.getString(R.string.channel_alarms), NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                // The service plays the sound itself, at alarm volume.
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
