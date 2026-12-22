package dev.omalauncher.voice

import dev.omalauncher.skydive.AskFirst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OffersTest {
    @Test fun theSameAskInOtherWordsCounts() {
        assertTrue(TaskHistory.alike("Order my usual coffee.", "please order my usual coffee"))
        assertFalse(TaskHistory.alike("text Dana I'm late", "text Sam I'm late"))
        assertFalse(TaskHistory.alike("open the calendar", "clear the calendar"))
        assertFalse(TaskHistory.alike("get me a car to the airport from home at 5 pm", "get me a car to the airport from home at 6 pm"))
    }

    @Test fun nothingThatSendsPaysOrDeletesIsOfferedToRunByItself() {
        assertTrue(AskFirst.mayRepeat(listOf(listOf("open", "Weather"), listOf("tap", "text", "Radar"))))
        assertTrue(AskFirst.mayRepeat(listOf(listOf("tap", "text", "Search"), listOf("type", "coffee"), listOf("key", "enter"))))
        assertFalse(AskFirst.mayRepeat(listOf(listOf("type", "hi"), listOf("key", "enter"))))
        assertFalse(AskFirst.mayRepeat(listOf(listOf("open", "Coffee"), listOf("tap", "text", "Place order"))))
        assertFalse(AskFirst.mayRepeat(emptyList()))
    }

    @Test fun liveThingsAreRecognized() {
        for (said in listOf("walk me through this form", "help me fill this out", "play a round with me", "scroll through my photos", "show me how to change this", "swipe through these for me")) assertTrue(said, VoiceSession.live(said))
        for (said in listOf("what's the weather", "text Dana I'm late", "play some music", "write a summary of this page", "help me find a good restaurant", "go through my email")) assertFalse(said, VoiceSession.live(said))
    }

    @Test fun skydiveGetsTheRequestWithoutItsName() {
        assertEquals("find me a flight to Boston", VoiceSession.requestIn("Start skydive and find me a flight to Boston"))
        assertEquals("order coffee", VoiceSession.requestIn("use Skydive to order coffee"))
        assertEquals("fill in this form", VoiceSession.requestIn("fill in this form with skydive"))
        assertEquals("order me a coffee", VoiceSession.requestIn("Go live and order me a coffee"))
        assertNull(VoiceSession.requestIn("start skydive"))
        assertNull(VoiceSession.requestIn("okay, go live"))
        assertNull(VoiceSession.requestIn("Skydive mode, please"))
    }

    @Test fun goingLiveIsSkydive() {
        for (said in listOf("Go live.", "okay, go live", "Gemini live", "start gemini live and read this", "use skydive for this", "sky dive")) assertTrue(said, VoiceSession.wantsSkydive(said))
        for (said in listOf("when does the game go live", "where do penguins live", "is the site live", "find live music")) assertFalse(said, VoiceSession.wantsSkydive(said))
    }
}
