package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstantTest {
    @Test fun shortCommandsAreUnderstoodOnThePhone() {
        assertEquals(Instant.Go("back"), Instant.read("Go back."))
        assertEquals(Instant.Go("back"), Instant.read("okay, back please"))
        assertEquals(Instant.Go("home"), Instant.read("Go to the home screen"))
        assertEquals(Instant.Scroll("down"), Instant.read("Scroll down a bit"))
        assertEquals(Instant.Scroll("down"), Instant.read("swipe up"))
        assertEquals(Instant.Open("google maps"), Instant.read("Can you open Google Maps?"))
        assertEquals(Instant.Tap("search"), Instant.read("Tap on the search button"))
        assertEquals(Instant.Stop, Instant.read("Stop!"))
        assertEquals(Instant.Stop, Instant.read("wait, wait"))
    }

    @Test fun anythingLongerIsLeftToGemini() {
        for (said in listOf("open Maps and find pizza near me then call them", "what's on my screen", "scroll", "find the back button", "don't stop", "tell her I'm going home")) {
            val read = Instant.read(said)
            if (read is Instant.Open) assertNull(Instant.app(read.name, listOf("Maps", "Phone"))) else assertNull(said, read)
        }
    }

    @Test fun anAppOrButtonHasToMatchExactlyAndAlone() {
        assertEquals("Maps", Instant.app("maps", listOf("Maps", "Google Maps Go", "Phone")))
        assertNull(Instant.app("messages", listOf("Messages", "messages")))
        val nodes = listOf(ScreenNode("Button", "Search", "", "", listOf(0, 0, 1, 1), click = true), ScreenNode("Button", "OK", "", "", listOf(0, 0, 1, 1), click = true), ScreenNode("Button", "Ok", "", "", listOf(0, 0, 1, 1), click = true))
        val view = ScreenView(ScreenApp("a", "A"), 10, 10, false, nodes, ids = listOf(5, 6, 7))
        assertEquals(5, Instant.target("search", view))
        assertNull(Instant.target("ok then", view))
        assertNull(Instant.target("ok", view))
    }
}
