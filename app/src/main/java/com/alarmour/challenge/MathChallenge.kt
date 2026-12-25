package com.alarmour.challenge

import com.alarmour.model.Difficulty
import kotlin.random.Random

data class MathProblem(val text: String, val answer: Int)

/**
 * Arithmetic problems that need an awake brain. Difficulty sets how hard each problem
 * is; how many must be solved in a row is chosen per alarm.
 */
object MathChallenge {
    /** The count used by alarms saved before the count could be chosen (v0.1.1). */
    fun legacyProblemCount(difficulty: Difficulty): Int = when (difficulty) {
        Difficulty.EASY -> 1
        Difficulty.MEDIUM -> 2
        Difficulty.HARD -> 3
    }

    private const val FIFTY = 50

    /**
     * Additions only, two-digit numbers:
     * easy is two numbers up to fifty that never carry (22 + 44), medium is three numbers
     * with one above fifty (46 + 53 + 29), hard is four numbers with two above fifty.
     */
    fun generate(difficulty: Difficulty, random: Random = Random.Default): MathProblem = when (difficulty) {
        Difficulty.EASY -> {
            val tens = random.nextInt(1, 5) to random.nextInt(1, 5)
            val units = random.nextInt(1, 9).let { it to random.nextInt(1, 10 - it) }
            sum(listOf(tens.first * 10 + units.first, tens.second * 10 + units.second))
        }
        Difficulty.MEDIUM -> sum(numbers(small = 2, big = 1, random))
        Difficulty.HARD -> sum(numbers(small = 2, big = 2, random))
    }

    private fun numbers(small: Int, big: Int, random: Random): List<Int> =
        (List(small) { random.nextInt(11, FIFTY + 1) } + List(big) { random.nextInt(FIFTY + 1, 70) }).shuffled(random)

    private fun sum(numbers: List<Int>) = MathProblem(numbers.joinToString(" + "), numbers.sum())

    /** Accepts surrounding spaces and a leading minus; anything non-numeric is wrong. */
    fun check(problem: MathProblem, input: String): Boolean =
        input.trim().replace('−', '-').toIntOrNull() == problem.answer
}
