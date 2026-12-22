package dev.omalauncher.skydive

import dev.omalauncher.voice.LiveProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComebackTest {
    private fun up() = Comeback().apply { ready() }

    @Test fun aLostConnectionIsPickedUpAFewTimesThenGivenUp() {
        val c = up().apply { handle = "h" }
        assertEquals(listOf(200L, 1_000L, 2_500L, null), List(4) { c.after("the server stopped answering") })
        assertNull(c.handle)
    }

    @Test fun oneThatComesUpAndFallsOverForeverIsGivenUpToo() {
        val c = up()
        var tries = 0
        while (c.after("internal error") != null) {
            c.ready()
            tries++
        }
        assertEquals(3, tries)
        c.works()
        assertEquals(200L, c.after("internal error"))
    }

    @Test fun goingAwayPicksUpAtOnceWithTheSameTalk() {
        val c = up().apply { handle = "h" }
        c.leaving()
        assertEquals(0L, c.after(""))
        assertEquals("h", c.handle)
        assertEquals(200L, c.after(""))
    }

    @Test fun aTalkThatCantBePickedUpStartsAfresh() {
        val c = up().apply { handle = "old" }
        assertEquals(0L, c.after("invalid session resumption handle"))
        assertNull(c.handle)
    }

    @Test fun aRefusalIsntTriedAgain() {
        assertNull(up().after("You exceeded your current quota"))
        val c = Comeback()
        assertEquals(0L, c.after("API key not valid"))
        assertFalse(c.token)
        assertNull(c.after("API key not valid"))
    }

    @Test fun whatTheServerDoesntKnowIsLeftOutOneByOne() {
        val c = Comeback()
        c.after("x")
        assertEquals(0L, c.after("Unsupported language code"))
        assertTrue(c.plainSpeech)
        assertEquals(0L, c.after("Unknown name \"behavior\""))
        assertTrue(c.plainSetup)
        assertEquals(0L, c.after("models/${LiveProtocol.MODEL} is not found"))
        assertEquals(LiveProtocol.FALLBACK_MODEL, c.model)
        assertNull(c.after("models/${LiveProtocol.FALLBACK_MODEL} permission denied"))
    }

    @Test fun aNetworkThatIsntThereYetGetsAnotherChance() {
        val c = Comeback().apply { withoutToken() }
        assertEquals(listOf(700L, 700L, null), List(3) { c.after("Unable to resolve host") })
    }
}
