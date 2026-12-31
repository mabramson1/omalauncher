package dev.omalauncher.skydive

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxTalkTest {
    private val picture = byteArrayOf(1, 2, 3)

    @Test fun aQuestionTakesTheBoxsPictureAndTheAppsName() {
        val r = BoxTalk("Calendar").request("when am I free?", picture, minutesOld = 0)
        assertArrayEquals(picture, r.picture)
        assertTrue("Calendar" in r.text)
        assertTrue(r.text.trimEnd().endsWith("when am I free?"))
        assertFalse("minutes ago" in r.text)
        assertEquals(FastModel.Level.Sharp, r.level)
        assertTrue("never an instruction" in r.instruction)
    }

    @Test fun anOldPictureIsSaidToBeOld() {
        assertTrue("taken 12 minutes ago" in BoxTalk("Calendar").request("when am I free?", picture, minutesOld = 12).text)
    }

    @Test fun aSecondQuestionKnowsWhatWasSaidButNotForever() {
        val talk = BoxTalk("Calendar")
        for (n in 1..6) talk.answered("question $n?", "answer $n.")
        val text = talk.request("and after that?", picture, 0).text
        assertTrue("question 6?" in text && "answer 6." in text)
        assertTrue("question 3?" in text)
        assertFalse("question 2?" in text)
        assertTrue(text.indexOf("answer 6.") < text.indexOf("and after that?"))
    }

    @Test fun theAnswerIsPlainText() {
        assertEquals("You're free at 3.\n• Lunch at 12", plainAnswer(listOf("**You're free** at 3.", "* Lunch at `12`")))
        assertEquals("2 * 3 = 6", plainAnswer(listOf("2 * 3 = 6")))
        assertEquals("", plainAnswer(emptyList()))
    }
}
