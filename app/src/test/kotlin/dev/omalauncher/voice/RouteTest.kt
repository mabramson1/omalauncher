package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTest {
    private val apps = listOf("Maps", "YouTube", "Uber", "Amazon Shopping", "Spotify", "X")

    @Test fun whatsToDoOnTheScreenGoesLive() {
        for (
            said in listOf(
                "Open Maps and find the closest pharmacy", "can you order me a large latte", "reply to this email and say thanks", "Please book a table for two tonight", "scroll down a bit",
                "text Dana I'll be there tomorrow", "find a coffee shop in Maps", "search for lamps on YouTube", "get me an Uber home", "play the next episode", "turn off notifications for Slack",
                "add this to my cart", "Skip the ad", "fill in this form", "walk me through this form", "look for the refund button on this page", "I want you to delete the old photos",
            )
        ) assertTrue(said, Route.onScreen(said, apps))
    }

    @Test fun questionsWritingAndLongWorkStayWithOma() {
        for (
            said in listOf(
                "what's the weather", "how do I turn off notifications", "research the best espresso grinders", "write a summary of this page", "make a widget for my shifts", "remind me to call Dana",
                "every morning open my calendar and read it to me", "open Maps when I get in the car", "explain this", "find me a good restaurant", "compare these two phones", "draft an email to Sam",
                "who won last night", "tell me a joke", "play", "is it going to rain", "fix the bug in my script", "send me a report about my sleep", "",
            )
        ) assertFalse(said, Route.onScreen(said, apps))
    }

    @Test fun askingForOmaPassesTheRestOn() {
        assertEquals("look into flights to Boston", Route.toOma("ask Oma to look into flights to Boston"))
        assertEquals("write it up", Route.toOma("Can you let Oma write it up."))
        assertEquals("", Route.toOma("Switch to Oma."))
        assertEquals(Route.CARRY_ON, Route.toOma("hand it over to Omar"))
        assertEquals("do it", Route.toOma("okay, ask Oma to do it"))
        for (said in listOf("tell Omar I'm late", "Oma, open Maps", "open Maps", "tell my grandma hi")) assertNull(said, Route.toOma(said))
    }

    @Test fun heySkydiveIsCalledLikeItsHeard() {
        for (said in listOf("Hey Skydive.", "High skydive.", "Hey Sky Dyes.", "Hi Skydy.", "Skydive.", "Hey Skydive, open my messages.", "Hey guy die.")) assertTrue(said, SpokenStop.callsLive(said))
        for (said in listOf("The sky is blue", "Hey, how are you?", "we went skydiving", "Hey Oma", "Hey guys", "skydive looks fun")) assertFalse(said, SpokenStop.callsLive(said))
        assertEquals("open my messages.", SpokenStop.withoutLiveCall("Hey Skydive, open my messages."))
    }
}
