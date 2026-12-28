package com.alarmour.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.alarmour.R
import com.alarmour.alarm.AlarmLog
import com.alarmour.alarm.RingService
import com.alarmour.challenge.MathChallenge
import com.alarmour.challenge.MathProblem
import com.alarmour.challenge.SequenceChallenge
import com.alarmour.data.AlarmStore
import com.alarmour.model.Alarm
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import java.time.LocalTime

/**
 * The screen shown while an alarm rings (over the lock screen). It hosts the challenge
 * that must be solved before the ringing stops. In preview mode it runs the same
 * challenge without any sound, so a challenge can be tried out from the edit screen.
 */
class RingActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var alarmId = -1
    private var preview = false
    /** Set once the user solved or snoozed, so leaving the screen doesn't restart the sound. */
    private var handled = false
    private var lastInteractionSent = 0L
    private lateinit var mode: DismissMode
    private lateinit var difficulty: Difficulty
    private var mathProblems = Alarm.DEFAULT_MATH_PROBLEMS

    private val stoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!preview) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_ring)
        // While ringing, Back does nothing: only the challenge stops the alarm.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if (preview) finish()
        }
        registerReceiver(stoppedReceiver, IntentFilter(RingService.ACTION_STOPPED), RECEIVER_NOT_EXPORTED)
        load(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        load(intent)
    }

    override fun onResume() {
        super.onResume()
        // Opened from a stale notification after the ringing already stopped.
        if (!preview && RingService.ringingAlarmId == -1) finish()
        else if (!preview) AlarmLog.add(this, "Alarm screen shown")
    }

    /** Any touch or key on a challenge pauses the sound (re-armed at most once a second). */
    override fun onUserInteraction() {
        super.onUserInteraction()
        noteInteraction()
    }

    private fun noteInteraction() {
        if (preview || handled || mode == DismissMode.BASIC) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastInteractionSent < 1_000) return
        lastInteractionSent = now
        RingService.interact(this)
    }

    override fun onPause() {
        super.onPause()
        // Leaving the challenge (Home, screen off) means not solving it: ring again now.
        if (!preview && !handled) RingService.leftScreen(this)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(stoppedReceiver)
        super.onDestroy()
    }

    private fun load(intent: Intent) {
        handler.removeCallbacksAndMessages(null)
        handled = false
        lastInteractionSent = 0L
        preview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
        val label: String
        if (preview) {
            mode = DismissMode.valueOf(intent.getStringExtra(EXTRA_MODE) ?: DismissMode.BASIC.name)
            difficulty = Difficulty.valueOf(intent.getStringExtra(EXTRA_DIFFICULTY) ?: Difficulty.MEDIUM.name)
            mathProblems = intent.getIntExtra(EXTRA_PROBLEMS, Alarm.DEFAULT_MATH_PROBLEMS)
            label = getString(R.string.preview_label)
        } else {
            alarmId = intent.getIntExtra(EXTRA_ID, -1)
            val alarm = AlarmStore.load(this).alarm(alarmId)
            mode = alarm?.mode ?: DismissMode.BASIC
            difficulty = alarm?.difficulty ?: Difficulty.MEDIUM
            mathProblems = alarm?.mathProblems ?: Alarm.DEFAULT_MATH_PROBLEMS
            label = alarm?.label.orEmpty()
        }
        val now = LocalTime.now()
        findViewById<TextView>(R.id.ring_time).text = Format.time(this, now.hour, now.minute)
        findViewById<TextView>(R.id.ring_label).apply {
            text = label
            visibility = if (label.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.ring_hint).visibility =
            if (!preview && mode != DismissMode.BASIC) View.VISIBLE else View.GONE
        findViewById<View>(R.id.basic_panel).visibility = View.GONE
        findViewById<View>(R.id.math_panel).visibility = View.GONE
        findViewById<View>(R.id.sequence_panel).visibility = View.GONE
        when (mode) {
            DismissMode.BASIC -> setUpBasic()
            DismissMode.MATH -> setUpMath()
            DismissMode.SEQUENCE -> setUpSequence()
        }
    }

    private fun solved() {
        handled = true
        if (!preview) RingService.dismiss(this)
        finish()
    }

    // ---- Basic --------------------------------------------------------------

    private fun setUpBasic() {
        findViewById<View>(R.id.basic_panel).visibility = View.VISIBLE
        findViewById<Button>(R.id.dismiss).setOnClickListener { solved() }
        findViewById<Button>(R.id.snooze).apply {
            visibility = if (preview) View.GONE else View.VISIBLE
            setOnClickListener {
                handled = true
                RingService.snooze(this@RingActivity)
                finish()
            }
        }
    }

    // ---- Math ---------------------------------------------------------------

    private var mathSolved = 0
    private lateinit var problem: MathProblem

    private fun setUpMath() {
        findViewById<View>(R.id.math_panel).visibility = View.VISIBLE
        mathSolved = 0
        val answer = findViewById<EditText>(R.id.math_answer)
        val submit = findViewById<Button>(R.id.math_submit)
        submit.setOnClickListener { checkMath() }
        // Soft-keyboard typing doesn't reach onUserInteraction; count it too.
        if (answer.tag == null) {
            answer.tag = "watched"
            answer.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (!s.isNullOrEmpty()) noteInteraction()
                }
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        answer.setOnEditorActionListener { _, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                checkMath()
                true
            } else {
                false
            }
        }
        nextProblem(feedback = null)
        answer.requestFocus()
    }

    private fun nextProblem(feedback: String?) {
        problem = MathChallenge.generate(difficulty)
        val total = mathProblems
        findViewById<TextView>(R.id.math_progress).text = getString(R.string.math_progress, mathSolved + 1, total)
        findViewById<TextView>(R.id.math_problem).text = getString(R.string.math_problem, problem.text)
        findViewById<TextView>(R.id.math_feedback).apply {
            text = feedback.orEmpty()
            visibility = if (feedback == null) View.INVISIBLE else View.VISIBLE
        }
        findViewById<EditText>(R.id.math_answer).text.clear()
    }

    private fun checkMath() {
        val input = findViewById<EditText>(R.id.math_answer).text.toString()
        if (input.isBlank()) return
        if (MathChallenge.check(problem, input)) {
            mathSolved++
            if (mathSolved >= mathProblems) solved() else nextProblem(null)
        } else {
            // A wrong answer gets a fresh problem, so guessing one answer repeatedly doesn't work.
            nextProblem(getString(R.string.math_wrong))
        }
    }

    // ---- Sequence -----------------------------------------------------------

    private lateinit var sequence: SequenceChallenge
    private val blocks = ArrayList<Button>()
    private var acceptingTaps = false

    private fun setUpSequence() {
        findViewById<View>(R.id.sequence_panel).visibility = View.VISIBLE
        sequence = SequenceChallenge(difficulty)
        val grid = findViewById<GridLayout>(R.id.sequence_grid)
        grid.removeAllViews()
        blocks.clear()
        grid.columnCount = sequence.gridSize
        grid.rowCount = sequence.gridSize
        val margin = resources.getDimensionPixelSize(R.dimen.block_margin)
        for (i in 0 until sequence.gridSize * sequence.gridSize) {
            val block = Button(this).apply {
                setBackgroundResource(R.drawable.block)
                contentDescription = getString(R.string.block_desc, i + 1)
                isSoundEffectsEnabled = false
                setOnClickListener { onBlockTap(i) }
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(i / sequence.gridSize, 1f),
                GridLayout.spec(i % sequence.gridSize, 1f),
            ).apply {
                width = 0
                height = 0
                setMargins(margin, margin, margin, margin)
            }
            grid.addView(block, params)
            blocks += block
        }
        playSequence(R.string.sequence_watch)
    }

    /** Lights the blocks one by one, then hands over to the user. */
    private fun playSequence(statusRes: Int) {
        acceptingTaps = false
        setStatus(getString(statusRes))
        updateSequenceProgress()
        val on = if (difficulty == Difficulty.HARD) 420L else 550L
        val gap = 220L
        var t = 700L
        sequence.sequence.forEach { index ->
            handler.postDelayed({ blocks[index].isActivated = true }, t)
            handler.postDelayed({ blocks[index].isActivated = false }, t + on)
            t += on + gap
        }
        handler.postDelayed({
            acceptingTaps = true
            setStatus(getString(R.string.sequence_your_turn))
        }, t)
    }

    private fun onBlockTap(index: Int) {
        if (!acceptingTaps) return
        val block = blocks[index]
        block.isActivated = true
        handler.postDelayed({ block.isActivated = false }, 160)
        when (sequence.tap(index)) {
            SequenceChallenge.TapResult.CORRECT -> updateSequenceProgress()
            SequenceChallenge.TapResult.COMPLETE -> {
                acceptingTaps = false
                updateSequenceProgress()
                handler.postDelayed({ solved() }, 250)
            }
            SequenceChallenge.TapResult.WRONG -> {
                acceptingTaps = false
                handler.postDelayed({ playSequence(R.string.sequence_wrong) }, 400)
            }
        }
    }

    private fun setStatus(text: String) {
        findViewById<TextView>(R.id.sequence_status).text = text
    }

    private fun updateSequenceProgress() {
        findViewById<TextView>(R.id.sequence_progress).text =
            getString(R.string.sequence_progress, sequence.progress, sequence.length)
    }

    companion object {
        private const val EXTRA_ID = "alarm_id"
        private const val EXTRA_PREVIEW = "preview"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_DIFFICULTY = "difficulty"
        private const val EXTRA_PROBLEMS = "problems"

        fun intent(context: Context, alarmId: Int): Intent =
            Intent(context, RingActivity::class.java).putExtra(EXTRA_ID, alarmId)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun previewIntent(context: Context, mode: DismissMode, difficulty: Difficulty, mathProblems: Int): Intent =
            Intent(context, RingActivity::class.java)
                .putExtra(EXTRA_PREVIEW, true)
                .putExtra(EXTRA_MODE, mode.name)
                .putExtra(EXTRA_DIFFICULTY, difficulty.name)
                .putExtra(EXTRA_PROBLEMS, mathProblems)
    }
}
