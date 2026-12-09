package com.alarmour.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import com.alarmour.R
import com.alarmour.data.AlarmStore
import com.alarmour.model.DismissMode
import com.alarmour.ui.RingActivity

/**
 * Plays the alarm sound and vibration while an alarm rings, and owns the full-screen
 * notification that brings up [RingActivity]. It lives only while ringing; leaving the
 * challenge screen does not stop it, only solving the challenge (or snoozing a basic
 * alarm) does. It gives up after [MAX_RING_MS] so a phone left alone does not drain.
 */
class RingService : Service() {
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stopRinging(missed = true) }
    private var alarmId = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1))
            ACTION_DISMISS -> stopRinging(missed = false)
            ACTION_SNOOZE -> {
                if (alarmId >= 0) AlarmScheduler.snooze(this, alarmId)
                stopRinging(missed = false)
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(id: Int) {
        val alarm = AlarmStore.load(this).alarm(id)
        if (alarm == null) {
            stopSelf()
            return
        }
        // A new alarm while one rings replaces it.
        stopOutputs()
        alarmId = id
        ringingAlarmId = id
        AlarmScheduler.cancelSnooze(this, id)

        createChannel(this)
        startForeground(
            NOTIFICATION_ID,
            buildNotification(alarm.label, alarm.mode),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        startSound()
        startVibration()
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MS)
        // When the screen is on, a full-screen intent only shows a heads-up; open the challenge anyway.
        runCatching { startActivity(RingActivity.intent(this, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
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

    private fun startSound() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@RingService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            // Before first unlock after a reboot, or with a missing ringtone, fall back to a beep.
            tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
            beepLoop.run()
            null
        }
    }

    private val beepLoop: Runnable = object : Runnable {
        override fun run() {
            val gen = tone ?: return
            gen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800)
            handler.postDelayed(this, 1500)
        }
    }

    private fun startVibration() {
        val vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        if (!vibrator.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)
        vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
    }

    private fun stopOutputs() {
        player?.run { runCatching { stop() }; release() }
        player = null
        handler.removeCallbacks(beepLoop)
        tone?.release()
        tone = null
        getSystemService(VibratorManager::class.java)?.defaultVibrator?.cancel()
    }

    private fun stopRinging(missed: Boolean) {
        handler.removeCallbacks(timeout)
        stopOutputs()
        if (missed) postMissed()
        ringingAlarmId = -1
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
        stopOutputs()
        ringingAlarmId = -1
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.alarmour.RING_START"
        const val ACTION_DISMISS = "com.alarmour.RING_DISMISS"
        const val ACTION_SNOOZE = "com.alarmour.RING_SNOOZE"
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

        fun startIntent(context: Context, alarmId: Int): Intent =
            Intent(context, RingService::class.java).setAction(ACTION_START)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)

        fun dismiss(context: Context) {
            context.startService(Intent(context, RingService::class.java).setAction(ACTION_DISMISS))
        }

        fun snooze(context: Context) {
            context.startService(Intent(context, RingService::class.java).setAction(ACTION_SNOOZE))
        }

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
