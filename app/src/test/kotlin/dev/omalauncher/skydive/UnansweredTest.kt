package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnansweredTest {
    private var clock = 0L
    private val unanswered = Unanswered { clock }

    private fun due(busy: Boolean = false) = unanswered.due(busy, 3_000)?.let { it.said to it.times }

    @Test fun whatNothingCameOfIsStillDue() {
        unanswered.ask("when is my checkout")
        assertNull(due())
        clock = 3_000
        assertEquals("when is my checkout" to 1, due())
        assertNull("it's given time again", due())
        clock = 6_000
        assertEquals("when is my checkout" to 2, due())
    }

    @Test fun theTimeCountsFromWhenNothingRunsAnyMore() {
        unanswered.ask("order a coffee")
        clock = 60_000
        assertNull(due(busy = true))
        clock = 62_000
        assertNull(due())
        clock = 63_000
        assertEquals("order a coffee" to 1, due())
    }

    @Test fun anAnswerSettlesIt() {
        unanswered.ask("order a coffee")
        unanswered.settle()
        clock = 60_000
        assertNull(due())
    }
}
