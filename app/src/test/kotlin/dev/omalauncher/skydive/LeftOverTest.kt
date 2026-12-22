package dev.omalauncher.skydive

import dev.omalauncher.Skydive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeftOverTest {
    private fun left(
        vararg lines: Pair<Boolean, String>,
        goal: String? = null,
        working: Boolean = false,
        done: Boolean = false,
    ) = Skydive.leftOver(lines.toList(), goal, working, done)

    @Test fun whatWasntAnsweredIsHandedOver() {
        assertEquals("order me a coffee", left(false to "hi", true to " order me a coffee"))
        assertEquals("order me a coffee", left(true to "order me a coffee", false to "on it", working = true))
        assertEquals("in Maps, find a pharmacy", left(true to "find me one", false to "sure", goal = "in Maps, find a pharmacy"))
    }

    @Test fun whatsDoneOrStoppedIsnt() {
        assertNull(left(true to "order me a coffee", false to "it's ordered"))
        assertNull(left(true to "order me a coffee", done = true))
        assertNull(left(true to "stop doing that"))
        assertNull(left(true to "thanks"))
        assertNull(left())
    }
}
