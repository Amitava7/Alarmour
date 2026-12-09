package com.alarmour.challenge

import com.alarmour.model.Difficulty
import kotlin.random.Random

/**
 * "Watch the blocks light up, then tap them in the same order."
 *
 * Pure state machine; the UI only renders [sequence] and feeds taps to [tap].
 */
class SequenceChallenge(
    val difficulty: Difficulty,
    private val random: Random = Random.Default,
) {
    enum class TapResult { CORRECT, COMPLETE, WRONG }

    val gridSize: Int = gridSize(difficulty)
    val length: Int = length(difficulty)

    var sequence: List<Int> = newSequence()
        private set
    var progress: Int = 0
        private set

    /** Records a tap on block [index]. A wrong tap reshuffles to a fresh sequence. */
    fun tap(index: Int): TapResult {
        if (sequence[progress] != index) {
            sequence = newSequence()
            progress = 0
            return TapResult.WRONG
        }
        progress++
        return if (progress == sequence.size) TapResult.COMPLETE else TapResult.CORRECT
    }

    /** No block repeats back-to-back, so every step is a visible change. */
    private fun newSequence(): List<Int> {
        val cells = gridSize * gridSize
        val out = ArrayList<Int>(length)
        while (out.size < length) {
            val next = random.nextInt(cells)
            if (out.isEmpty() || out.last() != next) out += next
        }
        return out
    }

    companion object {
        fun gridSize(difficulty: Difficulty): Int = if (difficulty == Difficulty.HARD) 4 else 3

        fun length(difficulty: Difficulty): Int = when (difficulty) {
            Difficulty.EASY -> 4
            Difficulty.MEDIUM -> 6
            Difficulty.HARD -> 8
        }
    }
}
