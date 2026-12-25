package com.alarmour.ui

import android.content.Context
import android.text.format.DateFormat
import com.alarmour.R
import com.alarmour.model.Alarm
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object Format {
    private val DAY_LETTERS = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun time(context: Context, hour: Int, minute: Int): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(pattern))
    }

    fun days(context: Context, days: Int): String = when (days) {
        0 -> context.getString(R.string.once)
        0x7F -> context.getString(R.string.every_day)
        0x1F -> context.getString(R.string.weekdays)
        0x60 -> context.getString(R.string.weekends)
        else -> DAY_LETTERS.indices.filter { days and (1 shl it) != 0 }.joinToString(" ") { DAY_LETTERS[it] }
    }

    fun mode(context: Context, alarm: Alarm): String {
        val mode = when (alarm.mode) {
            DismissMode.BASIC -> return context.getString(R.string.mode_basic)
            DismissMode.MATH -> context.getString(R.string.mode_math)
            DismissMode.SEQUENCE -> context.getString(R.string.mode_sequence)
        }
        val level = when (alarm.difficulty) {
            Difficulty.EASY -> context.getString(R.string.difficulty_easy)
            Difficulty.MEDIUM -> context.getString(R.string.difficulty_medium)
            Difficulty.HARD -> context.getString(R.string.difficulty_hard)
        }
        return if (alarm.mode == DismissMode.MATH) "$mode ×${alarm.mathProblems} ($level)" else "$mode ($level)"
    }

    /** "35 min", "1 h 5 min" */
    fun duration(minutes: Int): String =
        if (minutes < 60) "$minutes min" else "${minutes / 60} h" + if (minutes % 60 == 0) "" else " ${minutes % 60} min"

    /** "Rings in 7 h 05 min" */
    fun until(context: Context, now: ZonedDateTime, at: ZonedDateTime): String {
        val minutes = Duration.between(now, at).toMinutes().coerceAtLeast(0) + 1
        val d = minutes / (24 * 60)
        val h = (minutes / 60) % 24
        val m = minutes % 60
        val span = buildString {
            if (d > 0) append("$d d ")
            if (d > 0 || h > 0) append("$h h ")
            append("$m min")
        }
        return context.getString(R.string.rings_in, span)
    }
}
