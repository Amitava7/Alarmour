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

    fun generate(difficulty: Difficulty, random: Random = Random.Default): MathProblem = when (difficulty) {
        Difficulty.EASY -> {
            val a = random.nextInt(10, 50)
            val b = random.nextInt(10, 50)
            MathProblem("$a + $b", a + b)
        }
        Difficulty.MEDIUM -> {
            // Three two-digit numbers, addition only: e.g. 45 + 67 + 79.
            val a = random.nextInt(11, 100)
            val b = random.nextInt(11, 100)
            val c = random.nextInt(11, 100)
            MathProblem("$a + $b + $c", a + b + c)
        }
        Difficulty.HARD -> {
            val a = random.nextInt(12, 40)
            val b = random.nextInt(12, 30)
            val c = random.nextInt(100, 500)
            MathProblem("$a × $b − $c", a * b - c)
        }
    }

    /** Accepts surrounding spaces and a leading minus; anything non-numeric is wrong. */
    fun check(problem: MathProblem, input: String): Boolean =
        input.trim().replace('−', '-').toIntOrNull() == problem.answer
}
