package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun askingToBeWatchedNamesWhatIsShown() {
        assertEquals(Instant.Watch("order my usual coffee"), Instant.read("Watch me order my usual coffee."))
        assertEquals(Instant.Watch("turn on do not disturb"), Instant.read("Hey, let me show you how to turn on do not disturb"))
        assertEquals(Instant.Watch("check in"), Instant.read("learn how I check in"))
        assertEquals(Instant.Watch(""), Instant.read("Let me show you"))
        assertEquals(Instant.Watch(""), Instant.read("Watch me"))
        assertNull(Instant.read("let me show you a picture of the dog"))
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

    @Test fun severalStepsInOneBreath() {
        assertEquals(Instant.Several(listOf(Instant.Open("maps"), Instant.Tap("search"), Instant.Type("coffee"))), Instant.read("Open Maps, tap search, type coffee."))
        assertEquals(Instant.Several(listOf(Instant.Go("back"), Instant.Scroll("down"))), Instant.read("go back and then scroll down"))
        assertEquals(Instant.Several(listOf(Instant.Tap("message"), Instant.Type("Running late, see you at 7 and bring Sam"))), Instant.read("Tap message and type Running late, see you at 7 and bring Sam"))
        assertEquals("a name with and in it stays whole", Instant.Tap("settings and privacy"), Instant.read("tap Settings and privacy"))
        assertNull("one step it doesn't know leaves it all to Gemini", Instant.read("scroll down and tell me what you see"))
        assertNull(Instant.read("find the clinic's number and call them"))
    }

    @Test fun typingAndSearching() {
        assertEquals(Instant.Type("I'm running late"), Instant.read("Type I'm running late."))
        assertEquals(Instant.Search("Thai food near me"), Instant.read("Please search for Thai food near me"))
        assertEquals(Instant.Enter, Instant.read("press enter"))
        for (said in listOf("type a message to Dana saying hi", "type something nice", "search for shoes on Amazon", "search my email for the invoice")) assertNull(said, Instant.read(said).takeIf { it is Instant.Type || it is Instant.Search })
    }

    @Test fun repeatsAndTheEnds() {
        assertEquals(Instant.Scroll("down", 3), Instant.read("scroll down three times"))
        assertEquals(Instant.Go("back", 2), Instant.read("go back twice"))
        assertEquals(Instant.Again(1), Instant.read("Again!"))
        assertEquals(Instant.Again(1), Instant.read("do that again"))
        assertEquals(Instant.Again(2), Instant.read("two more times"))
        assertEquals(Instant.Keep("down"), Instant.read("keep scrolling"))
        assertEquals(Instant.Keep("up"), Instant.read("keep going up"))
        assertEquals(Instant.ToTheEnd("up"), Instant.read("scroll to the top"))
        assertEquals(Instant.ToTheEnd("down"), Instant.read("go to the bottom of the page"))
        assertEquals(Instant.Stop, Instant.read("stop scrolling"))
    }

    @Test fun numbersAndTheirOrder() {
        assertEquals(Instant.Numbers(true), Instant.read("Show numbers"))
        assertEquals(Instant.Numbers(false), Instant.read("hide the numbers"))
        assertEquals(Instant.Number(12), Instant.read("Twelve."))
        assertEquals(Instant.Number(27), Instant.read("tap number twenty seven"))
        assertEquals(Instant.Nth(2), Instant.read("Tap the second one"))
        assertEquals(Instant.Nth(1), Instant.read("open the first result"))
        assertEquals(Instant.Nth(-1), Instant.read("play the last song"))
    }

    private fun button(
        name: String,
        top: Int,
        parent: Int? = null,
        left: Int = 0,
        right: Int = 100,
    ) = ScreenNode("Button", name, "", "", listOf(left, top, right, top + 10), click = true, parent = parent)

    @Test fun aLooserNameWorksWhenOnlyOneButtonFits() {
        fun on(vararg names: String) = ScreenView(ScreenApp("a", "A"), 100, 1000, false, names.mapIndexed { i, n -> button(n, i * 20) })
        assertEquals(1, Instant.target("settings", on("Search", "Settings & privacy")))
        assertEquals(1, Instant.target("privacy", on("Search", "Settings & privacy")))
        assertEquals("the one that starts with it", 1, Instant.target("notifications", on("Turn off notifications", "Notifications and sounds")))
        assertNull("two fit", Instant.target("settings", on("Settings & privacy", "Settings for ads")))
        assertNull("a word inside another", Instant.target("set", on("Settings & privacy")))
        assertNull(Instant.target("ok", on("OK then")))
    }

    @Test fun theNthIsARowOfTheList() {
        val list = ScreenNode("List", "", "", "", listOf(0, 0, 100, 1000), scroll = true)
        val nodes = listOf(list, button("First video", 100, 0), button("More options", 100, 1, left = 90), button("Second video", 300, 0), button("Third video", 200, 0), button("Home", 990))
        val view = ScreenView(ScreenApp("a", "A"), 100, 1000, false, nodes)
        assertEquals(1, Instant.pick(1, view))
        assertEquals(4, Instant.pick(2, view))
        assertEquals(3, Instant.pick(-1, view))
        assertNull(Instant.pick(9, view))
        assertNull("no list", Instant.pick(1, ScreenView(ScreenApp("a", "A"), 100, 1000, false, listOf(button("One", 0), button("Two", 20)))))
    }

    @Test fun anAppByItsShorterName() {
        assertEquals("Maps", Instant.app("google maps", listOf("Maps", "Phone")))
        assertEquals("ChatGPT", Instant.app("chat gpt", listOf("ChatGPT", "Chat")))
        assertNull(Instant.app("map", listOf("Maps")))
    }

    @Test fun undoIsHeardInItsUsualWords() {
        for (said in listOf("Undo.", "undo that", "can you undo that please", "put it back", "change that back", "Turn it back how it was", "take that back")) assertEquals(said, Instant.Undo, Instant.read(said))
        for (said in listOf("go back", "undo send is a nice feature", "put the phone down", "back")) assertNotEquals(said, Instant.Undo, Instant.read(said))
    }

    @Test fun feedsAreScrolledUntilToldOtherwise() {
        for (said in listOf("doomscroll", "doom scroll for me", "keep scrolling", "Can you scroll through my feed for me?", "auto scroll", "scroll for me please", "scroll by yourself")) {
            assertTrue(said, Instant.read(said) is Instant.Keep)
        }
        assertEquals(Instant.Keep("up"), Instant.read("keep scrolling up"))
        assertEquals("one is one", Instant.Scroll("down"), Instant.read("scroll down"))
    }

    @Test fun thePaceCanBeTold() {
        for (said in listOf("faster", "a bit faster", "speed up", "go faster please")) assertEquals(said, Instant.Pace(faster = true), Instant.read(said))
        for (said in listOf("slower", "slow down", "not so fast", "a little slower")) assertEquals(said, Instant.Pace(faster = false), Instant.read(said))
    }
}
