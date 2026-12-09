package com.alarmour.ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TimePicker
import android.widget.Toast
import com.alarmour.R
import com.alarmour.alarm.AlarmScheduler
import com.alarmour.data.AlarmStore
import com.alarmour.model.Alarm
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import com.alarmour.model.Schedule
import java.time.ZonedDateTime

/** Create or edit one alarm. */
class EditAlarmActivity : Activity() {
    private lateinit var time: TimePicker
    private lateinit var label: EditText
    private lateinit var dayBoxes: List<CheckBox>
    private lateinit var group: Spinner
    private lateinit var mode: RadioGroup
    private lateinit var difficulty: RadioGroup
    private lateinit var difficultyBlock: View
    private var existing: Alarm? = null
    private var groupIds: List<Int?> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit)
        time = findViewById(R.id.time)
        label = findViewById(R.id.label)
        group = findViewById(R.id.group)
        mode = findViewById(R.id.mode)
        difficulty = findViewById(R.id.difficulty)
        difficultyBlock = findViewById(R.id.difficulty_block)
        val days = findViewById<LinearLayout>(R.id.days)
        dayBoxes = (0 until days.childCount).map { days.getChildAt(it) as CheckBox }
        time.setIs24HourView(DateFormat.is24HourFormat(this))

        val state = AlarmStore.load(this)
        existing = intent.getIntExtra(EXTRA_ID, -1).takeIf { it >= 0 }?.let(state::alarm)
        val groups = state.groups.sortedBy { it.name.lowercase() }
        groupIds = listOf<Int?>(null) + groups.map { it.id }
        group.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            listOf(getString(R.string.no_group)) + groups.map { it.name },
        )

        val a = existing
        if (a != null) {
            title = getString(R.string.edit_alarm)
            time.hour = a.hour
            time.minute = a.minute
            label.setText(a.label)
            dayBoxes.forEachIndexed { i, box -> box.isChecked = a.repeatsOn(i) }
            group.setSelection(groupIds.indexOf(a.groupId).coerceAtLeast(0))
            mode.check(modeIds.getValue(a.mode))
            difficulty.check(difficultyIds.getValue(a.difficulty))
        } else {
            title = getString(R.string.new_alarm)
            findViewById<View>(R.id.delete).visibility = View.GONE
            mode.check(R.id.mode_basic)
            difficulty.check(R.id.difficulty_medium)
            if (savedInstanceState == null) {
                // A new alarm defaults to the next whole hour.
                val next = ZonedDateTime.now().plusHours(1)
                time.hour = next.hour
                time.minute = 0
            }
        }
        updateDifficultyVisibility()
        mode.setOnCheckedChangeListener { _, _ -> updateDifficultyVisibility() }

        findViewById<View>(R.id.save).setOnClickListener { save() }
        findViewById<View>(R.id.cancel).setOnClickListener { finish() }
        findViewById<View>(R.id.delete).setOnClickListener { confirmDelete() }
        findViewById<View>(R.id.preview).setOnClickListener {
            startActivity(RingActivity.previewIntent(this, selectedMode(), selectedDifficulty()))
        }
    }

    private fun updateDifficultyVisibility() {
        difficultyBlock.visibility = if (selectedMode() == DismissMode.BASIC) View.GONE else View.VISIBLE
    }

    private fun selectedMode(): DismissMode =
        modeIds.entries.firstOrNull { it.value == mode.checkedRadioButtonId }?.key ?: DismissMode.BASIC

    private fun selectedDifficulty(): Difficulty =
        difficultyIds.entries.firstOrNull { it.value == difficulty.checkedRadioButtonId }?.key ?: Difficulty.MEDIUM

    private fun save() {
        val days = dayBoxes.foldIndexed(0) { i, acc, box -> if (box.isChecked) acc or (1 shl i) else acc }
        var savedId = -1
        val state = AlarmStore.update(this) { s ->
            savedId = existing?.id ?: s.nextId()
            val alarm = Alarm(
                id = savedId,
                hour = time.hour,
                minute = time.minute,
                label = label.text.toString().trim(),
                days = days,
                enabled = true, // Saving an alarm means you want it on.
                groupId = groupIds.getOrNull(group.selectedItemPosition),
                mode = selectedMode(),
                difficulty = selectedDifficulty(),
            )
            s.upsert(alarm)
        }
        val saved = state.alarm(savedId) ?: return finish()
        AlarmScheduler.cancelSnooze(this, saved.id)
        AlarmScheduler.schedule(this, state, saved)
        val now = ZonedDateTime.now()
        val message = if (state.isArmed(saved)) Format.until(this, now, Schedule.nextTrigger(saved, now))
        else getString(R.string.saved_group_off)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun confirmDelete() {
        val a = existing ?: return
        AlertDialog.Builder(this)
            .setMessage(R.string.delete_alarm_message)
            .setPositiveButton(R.string.delete) { _, _ ->
                AlarmScheduler.cancel(this, a.id)
                AlarmScheduler.cancelSnooze(this, a.id)
                AlarmStore.update(this) { it.removeAlarm(a.id) }
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        const val EXTRA_ID = "id"
        private val modeIds = mapOf(
            DismissMode.BASIC to R.id.mode_basic,
            DismissMode.MATH to R.id.mode_math,
            DismissMode.SEQUENCE to R.id.mode_sequence,
        )
        private val difficultyIds = mapOf(
            Difficulty.EASY to R.id.difficulty_easy,
            Difficulty.MEDIUM to R.id.difficulty_medium,
            Difficulty.HARD to R.id.difficulty_hard,
        )
    }
}
