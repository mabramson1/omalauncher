package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PatienceTest {
    @Test fun aSentenceThatStopsInTheMiddleIsntOver() {
        for (said in listOf("Text Dana that I'm running late and", "Remind me what Sam said about the", "Order me a large latte with.", "open my calendar, then", "um", "send it to", "I want to", "because", "find the nearest,")) {
            assertTrue(said, Patience.unfinished(said))
        }
        for (said in listOf("When is my check out?", "text Dana I'm late", "turn it on", "what's this about", "scroll down", "Log me in", "who is that", "")) assertFalse(said, Patience.unfinished(said))
    }

    @Test fun theMicrophoneStaysOpenWhileTheUserTalksHoweverOldTheTextIs() {
        val turn = Turn(quiet = 1_500, wait = 7_000)
        turn.began(0)
        turn.voice(true, 500)
        turn.text("Open my calendar", 1_000)
        assertNull("the text hasn't changed for nine seconds, but the voice goes on", turn.endsAt())
        turn.voice(false, 11_000)
        assertEquals(12_500L, turn.endsAt())
        turn.text("Open my calendar and find the meeting", 12_000)
        assertEquals("what was heard comes later than the pause, which still counts from the last word", 12_500L, turn.endsAt())
    }

    @Test fun aLongRequestMayHaveLongerPauses() {
        assertEquals(900L, Patience.rest("Order my usual coffee for pickup at eight", 900))
        assertEquals(1_400L, Patience.rest("Text Dana I'm running late and tell her to start without me because the consult is long.", 900))
    }

    @Test fun aSlowRecognizerCatchesUpBeforeThePauseCounts() {
        val turn = Turn(quiet = 1_500, wait = 7_000)
        turn.began(0)
        turn.voice(true, 500)
        turn.text("Open my calendar and find the meeting", 17_000)
        turn.voice(false, 15_400, toldAt = 17_000)
        assertEquals("what was said meanwhile isn't heard yet", 17_400L, turn.endsAt())
        turn.voice(true, 17_050)
        assertNull(turn.endsAt())
    }

    @Test fun anUnfinishedSentenceGetsTwoSecondsMore() {
        val turn = Turn(quiet = 1_500, wait = 7_000)
        turn.began(0)
        turn.voice(true, 100)
        turn.voice(false, 2_000)
        turn.text("Text Dana that I'm running late and", 2_400)
        assertEquals(5_500L, turn.endsAt())
    }

    @Test fun withNothingHeardYetItWaitsLonger() {
        val turn = Turn(quiet = 1_500, wait = 7_000)
        turn.began(1_000)
        assertEquals(8_000L, turn.endsAt())
        turn.voice(true, 3_000)
        turn.voice(false, 3_400)
        assertEquals("a cough isn't a command", 10_400L, turn.endsAt())
        assertNull(Turn(quiet = null, wait = null).apply { began(0) }.endsAt())
    }

    @Test fun aRecognizerThatDoesntTellVoicesGoesByItsWords() {
        val turn = Turn(quiet = 1_500, wait = 7_000)
        turn.began(0)
        turn.text("open maps", 2_000)
        assertEquals(3_500L, turn.endsAt())
        turn.text("open maps now", 3_000)
        assertEquals(4_500L, turn.endsAt())
    }
}
