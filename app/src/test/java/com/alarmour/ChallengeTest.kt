package com.alarmour

import com.alarmour.challenge.MathChallenge
import com.alarmour.challenge.MathProblem
import com.alarmour.challenge.SequenceChallenge
import com.alarmour.challenge.SequenceChallenge.TapResult
import com.alarmour.model.Difficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChallengeTest {
    @Test fun mathAnswersMatchTheirText() {
        val random = Random(42)
        for (d in Difficulty.entries) repeat(500) {
            val p = MathChallenge.generate(d, random)
            val expr = p.text.replace('×', '*').replace('−', '-')
            assertEquals(p.text, evaluate(expr), p.answer)
        }
    }

    private fun numbers(difficulty: Difficulty): List<List<Int>> {
        val random = Random(11)
        return List(1000) {
            val p = MathChallenge.generate(difficulty, random)
            assertTrue("only additions: ${p.text}", Regex("""\d\d( \+ \d\d)+""").matches(p.text))
            p.text.split(" + ").map { it.toInt() }.also { assertEquals(p.text, it.sum(), p.answer) }
        }
    }

    @Test fun easyIsTwoNumbersUpToFiftyWithoutCarrying() = numbers(Difficulty.EASY).forEach { n ->
        assertEquals(2, n.size)
        assertTrue("$n", n.all { it <= 50 })
        assertTrue("carries: $n", n.sumOf { it % 10 } < 10)
    }

    @Test fun mediumIsThreeNumbersWithOneAboveFifty() = numbers(Difficulty.MEDIUM).forEach { n ->
        assertEquals(3, n.size)
        assertEquals("$n", 1, n.count { it > 50 })
    }

    @Test fun hardIsFourNumbersWithTwoAboveFifty() = numbers(Difficulty.HARD).forEach { n ->
        assertEquals(4, n.size)
        assertEquals("$n", 2, n.count { it > 50 })
    }

    @Test fun legacyCountsMatchVersion011() {
        assertEquals(1, MathChallenge.legacyProblemCount(Difficulty.EASY))
        assertEquals(2, MathChallenge.legacyProblemCount(Difficulty.MEDIUM))
        assertEquals(3, MathChallenge.legacyProblemCount(Difficulty.HARD))
    }

    @Test fun mathCheckIsLenientOnFormatOnly() {
        val p = MathProblem("1 − 5", -4)
        assertTrue(MathChallenge.check(p, " -4 "))
        assertTrue(MathChallenge.check(p, "−4"))
        assertFalse(MathChallenge.check(p, "4"))
        assertFalse(MathChallenge.check(p, ""))
        assertFalse(MathChallenge.check(p, "abc"))
    }

    @Test fun sequenceSizesByDifficulty() {
        assertEquals(3 to 4, SequenceChallenge(Difficulty.EASY).let { it.gridSize to it.length })
        assertEquals(3 to 6, SequenceChallenge(Difficulty.MEDIUM).let { it.gridSize to it.length })
        assertEquals(4 to 8, SequenceChallenge(Difficulty.HARD).let { it.gridSize to it.length })
    }

    @Test fun sequenceHasNoBackToBackRepeatsAndStaysInGrid() {
        val random = Random(7)
        for (d in Difficulty.entries) repeat(200) {
            val c = SequenceChallenge(d, random)
            assertEquals(c.length, c.sequence.size)
            assertTrue(c.sequence.all { it in 0 until c.gridSize * c.gridSize })
            assertTrue(c.sequence.zipWithNext().none { (a, b) -> a == b })
        }
    }

    @Test fun correctTapsComplete() {
        val c = SequenceChallenge(Difficulty.MEDIUM, Random(1))
        val seq = c.sequence
        seq.dropLast(1).forEach { assertEquals(TapResult.CORRECT, c.tap(it)) }
        assertEquals(TapResult.COMPLETE, c.tap(seq.last()))
    }

    @Test fun wrongTapResetsWithNewSequence() {
        val c = SequenceChallenge(Difficulty.HARD, Random(3))
        val first = c.sequence
        c.tap(first[0])
        val wrong = (first[1] + 1) % (c.gridSize * c.gridSize)
        assertEquals(TapResult.WRONG, c.tap(wrong))
        assertEquals(0, c.progress)
        assertNotEquals(first, c.sequence)
    }

    /** Tiny evaluator for "a op b op c" with × binding tighter than + and -. */
    private fun evaluate(expr: String): Int {
        val tokens = expr.split(" ").filter { it.isNotBlank() }
        val terms = ArrayList<Int>()
        val ops = ArrayList<String>()
        var i = 0
        var current = tokens[i++].toInt()
        while (i < tokens.size) {
            val op = tokens[i++]
            val v = tokens[i++].toInt()
            if (op == "*") current *= v else { terms += current; ops += op; current = v }
        }
        terms += current
        var result = terms[0]
        ops.forEachIndexed { k, op -> result = if (op == "+") result + terms[k + 1] else result - terms[k + 1] }
        return result
    }
}
