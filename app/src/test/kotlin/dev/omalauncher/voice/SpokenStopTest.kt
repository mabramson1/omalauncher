package dev.omalauncher.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenStopTest {
    @Test fun stopIsHeardHoweverItsSaid() {
        for (said in listOf("Stop.", "stop", "Oma, stop!", "Hey Oma, stop.", "Hey Omar stop it", "Okay oh my, stop that.", "Stop, Oma.", "stop stop stop", "No, stop.", "please stop doing that", "Stop right now", "OK stop", "Stop the task.", "can you stop", "Hey computer, stop", "Abort")) {
            assertTrue(said, SpokenStop.matches(said) && SpokenStop.firm(said))
        }
        for (said in listOf("Cancel that", "never mind", "Nevermind.", "forget it", "That's enough.", "Hey Oma, cancel")) {
            assertTrue(said, SpokenStop.matches(said))
            assertFalse(said, SpokenStop.firm(said))
        }
    }

    @Test fun aRequestThatOnlyMentionsStoppingIsntAStop() {
        for (said in listOf("stop the music", "Stop at the pharmacy on the way", "find the bus stop", "cancel my appointment on Friday", "don't stop", "is it enough", "stop the timer", "how do I stop smoking", "")) {
            assertFalse(said, SpokenStop.matches(said))
            assertFalse(said, SpokenStop.hushes(said))
        }
    }

    @Test fun aNameHeardWrongBeforeStopIsStillAStop() {
        for (said in listOf("Alma stop.", "Oh my stop.", "Omer, stop.", "Almost stop.", "Oma stopped.", "Hey on my stop.", "Hey you almost stopped it.", "O must stop.")) assertTrue(said, SpokenStop.sounds(said))
        for (said in listOf("That's my stop.", "The bus stop", "He stopped by yesterday", "They stopped the heparin", "We almost stopped the drug", "Oma, stop the music", "it stopped")) assertFalse(said, SpokenStop.sounds(said))
    }

    @Test fun beQuietOnlySilencesIt() {
        for (said in listOf("Be quiet", "stop talking", "Oma, shut up please", "Hey Oma, stop talking.")) {
            assertTrue(said, SpokenStop.hushes(said))
            assertFalse(said, SpokenStop.matches(said))
        }
    }

    @Test fun theWakeWordIsTakenOffTheRequest() {
        assertEquals("open my messages", SpokenStop.unnamed("Hey Oma, open my messages"))
        assertEquals("What's the weather?", SpokenStop.unnamed("Hey, Omar. What's the weather?"))
        assertEquals("", SpokenStop.unnamed("Hey Oma."))
        assertEquals("text Omar I'm late", SpokenStop.unnamed("text Omar I'm late"))
        assertEquals("Omar is calling", SpokenStop.unnamed("Omar is calling"))
        assertEquals("okay, open Maps", SpokenStop.unnamed("okay, open Maps"))
        assertEquals("open the calendar.", SpokenStop.unnamed("Heyoma, open the calendar."))
    }

    @Test fun onlyWhatFollowsTheWakeWordCounts() {
        for ((said, rest) in listOf("so yeah. Hey Oma, open Maps" to "open Maps", "Heyoma stop." to "stop.", "Haoma, call Dana" to "call Dana", "Okay, Alma." to "", "Hey computer what time is it" to "what time is it")) assertEquals(said, rest, SpokenStop.afterTheCall(said))
        for (said in listOf("Hey, almost done here, give me five more minutes.", "Okay, all my patients are seen", "Hey, oh my, that is a lot of proteinuria.", "I had a coma patient", "They Omar", "the diploma is on the wall", "Hey, oh man, I forgot")) assertEquals(said, null, SpokenStop.afterTheCall(said))
    }

    @Test fun itsCalledOnlyAtTheStartOfWhatsSaid() {
        for (said in listOf("Hi Oma.", "Hioma.", "Hyoma", "Hey Oma!", "Highoma.", "Hi, Oma, open Maps", "Hey computer", "So, hey Oma.")) assertTrue(said, SpokenStop.calls(said))
        for (said in listOf("Oma is my grandmother", "I told her all about it and then said hey Oma, open Maps", "Hi, how are you?", "Hi mom.", "Hey honey", "Hi Tom, are you there?", "")) assertFalse(said, SpokenStop.calls(said))
        assertTrue(SpokenStop.calls("Pay, Homer.", listOf("pay homer")))
    }

    @Test fun whatWasSaidDuringTheHandoverIsKept() {
        val tail = Tail(6)
        for (i in 0 until 5) tail.add(floatArrayOf(i * 2f, i * 2f + 1))
        var released = 0
        val lead = Lead(tail) { released++ }
        assertArrayEquals(floatArrayOf(4f, 5f, 6f, 7f, 8f, 9f), lead.take(), 0f)
        assertEquals(0, lead.take().size)
        lead.drop()
        assertEquals(1, released)

        tail.add(FloatArray(4) { 1f })
        tail.add(FloatArray(4) { 2f }, 2)
        tail.keep(2)
        assertArrayEquals(floatArrayOf(2f, 2f), tail.take(), 0f)
    }

    @Test fun aQuietMicrophoneIsTurnedUpAndALoudOneLeftAlone() {
        val gain = WakeWord.Gain()
        val loud = FloatArray(1600) { 0.3f }
        assertTrue(gain.level(loud) === loud)
        val quiet = FloatArray(1600) { 0.005f }
        var last = quiet
        repeat(400) { last = gain.level(quiet) }
        assertEquals(0.05f, last[0], 0.001f)
        assertEquals(0.1f, gain.level(FloatArray(1600) { 0.1f })[0], 0.001f)
    }

    @Test
    fun namesItWasTaughtCountAsTheCall() {
        val names = SpokenStop.names(listOf("Hey Oma.", "Pay Homer.", "pay homer", "Hey!", "one two three four five"))
        assertEquals(listOf("pay homer"), names)
        assertEquals("open Maps", SpokenStop.afterTheCall("Pay, Homer. open Maps", names))
        assertEquals(null, SpokenStop.afterTheCall("Pay, Homer. open Maps"))
        assertEquals(null, SpokenStop.afterTheCall("Repay Homers debt", names))
    }
}
