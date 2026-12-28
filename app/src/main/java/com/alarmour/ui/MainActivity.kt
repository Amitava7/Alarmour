package com.alarmour.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.alarmour.R
import com.alarmour.alarm.AlarmLog
import com.alarmour.alarm.AlarmScheduler
import com.alarmour.data.AlarmStore
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmGroup
import com.alarmour.model.AlarmState
import com.alarmour.model.QuickAlarm
import com.alarmour.model.Schedule
import java.time.ZonedDateTime

/** The alarm list: alarms sorted by time under their group headers, ungrouped last. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var banner: TextView
    private lateinit var nextText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list)
        banner = findViewById(R.id.banner)
        nextText = findViewById(R.id.next_alarm)
        findViewById<View>(R.id.add_alarm).setOnClickListener {
            startActivity(Intent(this, EditAlarmActivity::class.java))
        }
        findViewById<View>(R.id.add_group).setOnClickListener { editGroup(null) }
        findViewById<View>(R.id.quick_alarm).setOnClickListener { newQuickAlarm() }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        val missed = AlarmScheduler.repair(this, AlarmStore.load(this), "found when the app was opened")
        render()
        if (missed.isNotEmpty()) showMissed(missed)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(R.string.history).setOnMenuItemClickListener { showHistory(); true }
        return true
    }

    private fun showMissed(missed: List<Alarm>) {
        AlertDialog.Builder(this)
            .setTitle(R.string.missed_alarms_title)
            .setMessage(getString(R.string.missed_alarms_message, missed.joinToString { Format.time(this, it.hour, it.minute) }))
            .setPositiveButton(R.string.history) { _, _ -> showHistory() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showHistory() {
        val text = AlarmLog.report(this, AlarmStore.load(this))
        AlertDialog.Builder(this)
            .setTitle(R.string.history)
            .setMessage(text)
            .setPositiveButton(R.string.copy) { _, _ ->
                // Android 13+ shows its own "copied" confirmation.
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(getString(R.string.history), text))
            }
            .setNeutralButton(R.string.share) { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        render()
    }

    private fun render() {
        renderBanner()
        val state = AlarmStore.load(this)
        list.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val now = ZonedDateTime.now()

        val quick = state.quickAlarms()
        if (quick.isNotEmpty()) list.addView(section(inflater, R.string.quick_alarms))
        quick.forEach { list.addView(quickRow(inflater, it)) }

        state.groups.sortedBy { it.name.lowercase() }.forEach { group ->
            list.addView(groupHeader(inflater, state, group))
            state.alarmsInGroup(group.id).forEach { list.addView(alarmRow(inflater, state, it, now)) }
        }
        val ungrouped = state.alarmsInGroup(null)
        if (ungrouped.isNotEmpty() && (state.groups.isNotEmpty() || quick.isNotEmpty())) {
            list.addView(section(inflater, if (state.groups.isEmpty()) R.string.alarms else R.string.ungrouped))
        }
        ungrouped.forEach { list.addView(alarmRow(inflater, state, it, now)) }
        if (state.alarms.isEmpty() && state.groups.isEmpty()) {
            list.addView(inflater.inflate(R.layout.item_empty, list, false))
        }

        val next = state.armedAlarms().minByOrNull { Schedule.nextTrigger(it, now) }
        nextText.text = if (next == null) getString(R.string.no_alarms_on)
        else Format.until(this, now, Schedule.nextTrigger(next, now))
    }

    private fun renderBanner() {
        val nm = getSystemService(NotificationManager::class.java)
        val (message, action) = when {
            !nm.areNotificationsEnabled() -> R.string.perm_notifications to Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            !nm.canUseFullScreenIntent() -> R.string.perm_full_screen to Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"),
            )
            // Samsung may put an optimized app to sleep, which deletes its alarms.
            !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) ->
                R.string.perm_battery to Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            else -> null to null
        }
        banner.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null && action != null) {
            banner.setText(message)
            banner.setOnClickListener { runCatching { startActivity(action) } }
        }
    }

    private fun groupHeader(inflater: LayoutInflater, state: AlarmState, group: AlarmGroup): View {
        val view = inflater.inflate(R.layout.item_group, list, false)
        val alarms = state.alarmsInGroup(group.id)
        view.findViewById<TextView>(R.id.group_name).text = group.name
        view.findViewById<TextView>(R.id.group_count).text =
            resources.getQuantityString(R.plurals.alarm_count, alarms.size, alarms.size)
        view.findViewById<Switch>(R.id.group_switch).apply {
            isChecked = group.enabled
            contentDescription = getString(R.string.group_switch_desc, group.name)
            setOnCheckedChangeListener { _, on -> setGroupEnabled(group.id, on) }
        }
        view.setOnClickListener { editGroup(group) }
        return view
    }

    private fun alarmRow(inflater: LayoutInflater, state: AlarmState, alarm: Alarm, now: ZonedDateTime): View {
        val view = inflater.inflate(R.layout.item_alarm, list, false)
        val armed = state.isArmed(alarm)
        val groupOff = state.group(alarm.groupId)?.enabled == false
        view.findViewById<TextView>(R.id.alarm_time).text = Format.time(this, alarm.hour, alarm.minute)
        val details = listOfNotNull(
            alarm.label.takeIf { it.isNotBlank() },
            Format.days(this, alarm.days),
            Format.mode(this, alarm),
        ).joinToString(" · ")
        view.findViewById<TextView>(R.id.alarm_details).text =
            if (groupOff && alarm.enabled) "$details\n${getString(R.string.group_is_off)}" else details
        view.alpha = if (armed) 1f else 0.45f
        view.findViewById<Switch>(R.id.alarm_switch).apply {
            isChecked = alarm.enabled
            setOnCheckedChangeListener { _, on -> setAlarmEnabled(alarm.id, on) }
        }
        view.setOnClickListener {
            startActivity(Intent(this, EditAlarmActivity::class.java).putExtra(EditAlarmActivity.EXTRA_ID, alarm.id))
        }
        return view
    }

    private fun section(inflater: LayoutInflater, title: Int): View =
        inflater.inflate(R.layout.item_section, list, false).also { (it as TextView).setText(title) }

    /** A running quick alarm: a live countdown, when it rings, and a button to cancel it. */
    private fun quickRow(inflater: LayoutInflater, alarm: Alarm): View {
        val view = inflater.inflate(R.layout.item_quick, list, false)
        view.findViewById<Chronometer>(R.id.quick_countdown).apply {
            base = SystemClock.elapsedRealtime() + (alarm.quickAt ?: 0) - System.currentTimeMillis()
            start()
        }
        view.findViewById<TextView>(R.id.quick_rings_at).text =
            getString(R.string.rings_at, Format.time(this, alarm.hour, alarm.minute))
        view.findViewById<View>(R.id.quick_cancel).setOnClickListener {
            AlarmScheduler.cancel(this, alarm.id)
            AlarmStore.update(this) { it.removeAlarm(alarm.id) }
            render()
        }
        return view
    }

    private fun newQuickAlarm() {
        val view = layoutInflater.inflate(R.layout.dialog_quick, FrameLayout(this), false)
        var minutes = 0
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.quick_alarm)
            .setView(view)
            .setPositiveButton(R.string.start) { _, _ -> startQuickAlarm(minutes) }
            .setNegativeButton(R.string.cancel, null)
            .show()
        fun show() {
            view.findViewById<TextView>(R.id.quick_total).text = Format.duration(minutes)
            view.findViewById<TextView>(R.id.quick_rings_at).text = if (minutes == 0) getString(R.string.quick_hint) else {
                val at = ZonedDateTime.now().plusMinutes(minutes.toLong())
                getString(R.string.rings_at, Format.time(this, at.hour, at.minute))
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = minutes > 0
        }
        mapOf(R.id.plus_1 to 1, R.id.plus_5 to 5, R.id.plus_10 to 10).forEach { (id, more) ->
            view.findViewById<View>(id).setOnClickListener {
                minutes = QuickAlarm.add(minutes, more)
                show()
            }
        }
        view.findViewById<View>(R.id.quick_reset).setOnClickListener {
            minutes = 0
            show()
        }
        show()
    }

    private fun startQuickAlarm(minutes: Int) {
        var id = -1
        val state = AlarmStore.update(this) { s ->
            id = s.nextId()
            s.upsert(QuickAlarm.create(id, minutes, ZonedDateTime.now()))
        }
        state.alarm(id)?.let { AlarmScheduler.schedule(this, state, it) }
        render()
    }

    private fun setAlarmEnabled(id: Int, on: Boolean) {
        val state = AlarmStore.update(this) { s -> s.alarm(id)?.let { s.upsert(it.copy(enabled = on)) } ?: s }
        state.alarm(id)?.let { AlarmScheduler.schedule(this, state, it) }
        render()
    }

    /** The group switch arms or silences every alarm in the group at once. */
    private fun setGroupEnabled(groupId: Int, on: Boolean) {
        val state = AlarmStore.update(this) { it.setGroupEnabled(groupId, on) }
        state.alarmsInGroup(groupId).forEach { AlarmScheduler.schedule(this, state, it) }
        render()
    }

    private fun editGroup(group: AlarmGroup?) {
        val input = EditText(this).apply {
            setText(group?.name.orEmpty())
            setHint(R.string.group_name_hint)
            setSingleLine()
            setSelection(text.length)
        }
        val pad = resources.getDimensionPixelSize(R.dimen.dialog_padding)
        val frame = android.widget.FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (group == null) R.string.new_group else R.string.edit_group)
            .setView(frame)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim().ifBlank { getString(R.string.group_default_name) }
                AlarmStore.update(this) { s ->
                    s.upsertGroup(group?.copy(name = name) ?: AlarmGroup(s.nextGroupId(), name))
                }
                render()
            }
            .setNegativeButton(R.string.cancel, null)
        if (group != null) {
            dialog.setNeutralButton(R.string.delete_group) { _, _ -> deleteGroup(group) }
        }
        dialog.show()
    }

    private fun deleteGroup(group: AlarmGroup) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_group_title, group.name))
            .setMessage(R.string.delete_group_message)
            .setPositiveButton(R.string.delete) { _, _ ->
                val state = AlarmStore.update(this) { it.removeGroup(group.id) }
                // Former members now follow only their own switch.
                AlarmScheduler.rearmAll(this, state)
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
