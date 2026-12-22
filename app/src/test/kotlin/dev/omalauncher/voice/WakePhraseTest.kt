package dev.omalauncher.voice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseTest {
    @After fun back() = SpokenStop.answersTo(null)

    @Test fun anyFewWordsCanWakeIt() {
        assertEquals("hey nova", WakeWordModel.own(" Hey, Nova! ")?.said)
        assertEquals("one that's there already is that one", "HeyOma", WakeWordModel.own("Hey Oma")?.name)
        for (no in listOf("", "abc", "one two three four five", "nova stop")) assertNull(no, WakeWordModel.own(no))
        assertTrue(WakeWordModel.easilyMistaken(WakeWordModel.own("jack")!!))
        assertFalse(WakeWordModel.easilyMistaken(WakeWordModel.own("computer nova")!!))
    }

    @Test fun itIsKeptAndEachHasItsOwnLesson() {
        val nova = WakeWordModel.own("hey nova")!!
        assertEquals(nova, WakeWordModel.phrase(nova.name, nova.said))
        assertEquals("HeyOma", WakeWordModel.phrase("Own", "").name)
        assertEquals("OkayOma", WakeWordModel.phrase("OkayOma", null).name)
        assertEquals("HeyOma", WakeWordModel.phrases[0].word.key)
        assertEquals("nova, stop", nova.stop.said)
        assertNotEquals(nova.word.key, WakeWordModel.own("jarvis")!!.word.key)
        assertEquals("computer, stop", WakeWordModel.phrases[2].stop.said)
    }

    @Test fun itsOwnNameIsLeftOutOfWhatYouSay() {
        SpokenStop.answersTo("hey nova")
        assertEquals("open Maps", SpokenStop.unnamed("Hey Nova, open Maps"))
        assertTrue(SpokenStop.firm("Nova, stop!"))
        assertTrue(SpokenStop.firm("stop, Nova"))
        assertEquals("Novartis called", SpokenStop.unnamed("Novartis called"))
        SpokenStop.answersTo(null)
        assertFalse(SpokenStop.firm("Nova, stop!"))
    }
}
