package com.alarmour.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import kotlin.math.roundToInt

/**
 * The alarm's sound and vibration, at a chosen volume.
 *
 * The volume is applied by setting the system alarm volume for as long as this plays
 * and restoring it afterwards, so "100%" means the phone's full alarm volume whatever
 * the alarm slider in Settings was left at.
 */
class AlarmSound(private val context: Context, private val volumePercent: Int, private val vibrate: Boolean = true) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var savedStreamVolume: Int? = null
    var isPlaying = false
        private set
    /** What is making the noise, for the alarm history. */
    val source: String get() = if (player != null) "alarm sound" else if (tone != null) "backup beep" else "NO SOUND, vibration only"

    /** What the phone reports about the sound right now; "playing" but muted means a setting silenced it. */
    fun check(): String {
        val stream = AudioManager.STREAM_ALARM
        val playing = runCatching { player?.isPlaying == true }.getOrDefault(false) || (tone != null && isPlaying)
        return "$source, playing ${if (playing) "yes" else "NO"}, alarm volume ${audio.getStreamVolume(stream)}/" +
            "${audio.getStreamMaxVolume(stream)}${if (audio.isStreamMute(stream)) ", MUTED" else ""}"
    }

    private val beepLoop: Runnable = object : Runnable {
        override fun run() {
            val gen = tone ?: return
            gen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800)
            handler.postDelayed(this, 1500)
        }
    }

    fun start() {
        if (player == null && tone == null) prepare()
        resume()
    }

    fun pause() {
        if (!isPlaying) return
        isPlaying = false
        player?.let { runCatching { it.pause() } }
        handler.removeCallbacks(beepLoop)
        vibrator?.cancel()
    }

    fun resume() {
        if (isPlaying) return
        isPlaying = true
        player?.let { runCatching { it.start() } }
        if (tone != null) beepLoop.run()
        if (vibrate && vibrator?.hasVibrator() == true) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        }
    }

    fun release() {
        pause()
        player?.release()
        player = null
        tone?.release()
        tone = null
        savedStreamVolume?.let { runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } }
        savedStreamVolume = null
    }

    private fun prepare() {
        val stream = AudioManager.STREAM_ALARM
        val index = streamIndexFor(volumePercent, audio.getStreamMinVolume(stream), audio.getStreamMaxVolume(stream))
        // If the system refuses (e.g. a Do Not Disturb policy), fall back to scaling the player.
        val streamSet = runCatching {
            val previous = audio.getStreamVolume(stream)
            audio.setStreamVolume(stream, index, 0)
            savedStreamVolume = previous
        }.isSuccess
        val playerGain = if (streamSet) 1f else volumePercent / 100f

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(context, uri)
                isLooping = true
                setVolume(playerGain, playerGain)
                prepare()
            }
        } catch (e: Exception) {
            // Before first unlock after a reboot, or with a missing ringtone, fall back to a beep.
            tone = runCatching { ToneGenerator(stream, (playerGain * 100).roundToInt()) }.getOrNull()
            null
        }
    }
}

/** Maps a volume percent onto the alarm stream's volume steps, never below its first audible step. */
fun streamIndexFor(percent: Int, min: Int, max: Int): Int {
    val p = percent.coerceIn(0, 100)
    return (min + (max - min) * p / 100.0).roundToInt().coerceIn(maxOf(min, 1), max)
}
