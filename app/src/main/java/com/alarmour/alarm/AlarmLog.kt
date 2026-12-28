package com.alarmour.alarm

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmState
import com.alarmour.model.DismissMode
import com.alarmour.model.Schedule
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * A short on-device history of what happened to each alarm, so "it didn't ring" can be
 * answered with facts. Also remembers when each alarm should fire, to notice the ones
 * that never did. Written only when something happens; nothing leaves the phone unless
 * the user shares it.
 */
@SuppressLint("ApplySharedPref") // the process may be gone a moment after an alarm event
object AlarmLog {
    private const val PREFS = "alarmour_log" // not in the backup rules: it describes this install only
    private const val LINES = "lines"
    private const val BOOTS = "boot_count"
    private const val ARMED = "armed_"
    private const val MAX_LINES = 500
    private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val FORMAT = DateTimeFormatter.ofPattern("EEE d MMM HH:mm:ss")

    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(FORMAT)

    @Synchronized
    fun add(context: Context, message: String) {
        val p = prefs(context)
        val lines = p.getString(LINES, "").orEmpty().lines().filter { it.isNotEmpty() }
        val next = (lines + "${time(System.currentTimeMillis())}  $message").takeLast(MAX_LINES)
        p.edit().putString(LINES, next.joinToString("\n")).commit()
    }

    /** Newest first. */
    fun text(context: Context): String =
        prefs(context).getString(LINES, "").orEmpty().lines().filter { it.isNotEmpty() }.reversed().joinToString("\n")

    /** Uses Android's own restart counter. False the first time, when there is nothing to compare with. */
    fun phoneRestartedSinceLastCheck(context: Context): Boolean {
        val count = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        val before = prefs(context).getInt(BOOTS, -1)
        if (count != before) prefs(context).edit().putInt(BOOTS, count).commit()
        return before != -1 && count != before
    }

    fun setArmed(context: Context, id: Int, atMs: Long) {
        prefs(context).edit().putLong(ARMED + id, atMs).commit()
    }

    fun clearArmed(context: Context, id: Int) {
        prefs(context).edit().remove(ARMED + id).commit()
    }

    fun armed(context: Context): Map<Int, Long> = prefs(context).all.entries
        .filter { it.key.startsWith(ARMED) && it.value is Long }
        .associate { it.key.removePrefix(ARMED).toInt() to it.value as Long }

    /**
     * Everything needed to debug from a paste: versions, settings, every alarm as the app
     * sees it and whether Android really holds it, then the history. Alarm labels and group
     * names are left out on purpose, since this is made to be shared.
     */
    fun report(context: Context, state: AlarmState): String = buildString {
        val now = ZonedDateTime.now()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
        appendLine("Alarmour $version, Android ${Build.VERSION.RELEASE}, ${Build.MODEL}, ${Build.DISPLAY}")
        appendLine("Now ${time(System.currentTimeMillis())} ${now.zone}")
        appendLine(conditions(context))
        appendLine("Phone's next alarm (any app): ${next?.let(::time) ?: "none"}")
        appendLine(lastStops(context))
        appendLine()
        appendLine("ALARMS")
        if (state.alarms.isEmpty()) appendLine("none")
        state.alarms.sortedBy { it.id }.forEach { a ->
            val group = state.group(a.groupId)
            append("${describe(a)}, ${if (a.enabled) "on" else "off"}")
            if (group != null) append(", group ${group.id} ${if (group.enabled) "on" else "OFF"}")
            if (state.isArmed(a)) {
                append(", next ${time(Schedule.nextTrigger(a, now).toInstant().toEpochMilli())}")
                append(if (AlarmScheduler.isHeldByAndroid(context, a.id)) ", held by Android" else ", NOT HELD BY ANDROID")
            }
            appendLine()
        }
        appendLine()
        appendLine("HISTORY (newest first)")
        append(text(context).ifEmpty { "nothing recorded yet" })
    }

    /** One alarm without its label: "Alarm 3 06:30 Mon Tue, MATH MEDIUM x3, volume 80%". */
    fun describe(a: Alarm): String {
        val days = when {
            a.isQuick -> "quick"
            !a.repeats -> "once"
            else -> DAYS.filterIndexed { i, _ -> a.repeatsOn(i) }.joinToString(" ")
        }
        val mode = when (a.mode) {
            DismissMode.BASIC -> "BASIC"
            DismissMode.MATH -> "MATH ${a.difficulty} x${a.mathProblems}"
            DismissMode.SEQUENCE -> "SEQUENCE ${a.difficulty}"
        }
        return "Alarm ${a.id} %02d:%02d $days, $mode, volume ${a.volume}%%".format(a.hour, a.minute)
    }

    /** Phone settings that decide whether an alarm can be heard. */
    fun conditions(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java)
        val am = context.getSystemService(ActivityManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val dnd = when (nm.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> "off"
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "on (${alarmsInDnd(nm)})"
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> "on (alarms only)"
            NotificationManager.INTERRUPTION_FILTER_NONE -> "on (total silence, alarms muted)"
            else -> "unknown"
        }
        return "Do Not Disturb $dnd, alarm volume ${audio.getStreamVolume(AudioManager.STREAM_ALARM)}/" +
            "${audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)}, notifications ${onOff(nm.areNotificationsEnabled())}, " +
            "full-screen ${onOff(nm.canUseFullScreenIntent())}, battery ${
                when {
                    am.isBackgroundRestricted -> "Restricted"
                    pm.isIgnoringBatteryOptimizations(context.packageName) -> "Unrestricted"
                    else -> "Optimized"
                }
            }"
    }

    /** Sleep modes use this setting: with alarms not allowed, an alarm runs but makes no sound. */
    private fun alarmsInDnd(nm: NotificationManager): String = runCatching {
        val allowed = nm.consolidatedNotificationPolicy.priorityCategories and
            NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
        if (allowed) "alarms allowed" else "ALARMS MUTED"
    }.getOrDefault("priority only")

    private fun onOff(on: Boolean) = if (on) "allowed" else "BLOCKED"

    /** Why Android last ended the app, and whether it had been force-stopped before this start. */
    fun lastStops(context: Context): String {
        val am = context.getSystemService(ActivityManager::class.java)
        val exits = am.getHistoricalProcessExitReasons(null, 0, 3).joinToString("; ") {
            "${time(it.timestamp)} ${reason(it.reason)}${it.description?.let { d -> " ($d)" }.orEmpty()}"
        }.ifEmpty { "none recorded" }
        val forced = Build.VERSION.SDK_INT >= 35 &&
            am.getHistoricalProcessStartReasons(1).firstOrNull()?.wasForceStopped() == true
        return "App stops: $exits${if (forced) ". The app HAD BEEN FORCE-STOPPED before it was opened" else ""}"
    }

    private fun reason(code: Int) = when (code) {
        ApplicationExitInfo.REASON_USER_REQUESTED -> "force-stopped or closed by user/system request"
        ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped"
        ApplicationExitInfo.REASON_CRASH -> "crashed"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_FREEZER -> "frozen"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "resource limit"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "app updated"
        else -> "reason $code"
    }
}
