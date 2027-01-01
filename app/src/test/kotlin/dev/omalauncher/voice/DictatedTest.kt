package dev.omalauncher.voice

import android.text.InputType
import dev.omalauncher.voice.Dictated.Said
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictatedTest {
    private class Paper(
        var text: String = "",
    ) : Dictated.Field {
        var trying = ""

        override fun before(most: Int) = text.takeLast(most)

        override fun put(
            words: String,
            cut: Int,
        ) {
            trying = ""
            text = text.dropLast(cut) + words
        }

        override fun tries(words: String) {
            trying = words
        }
    }

    private fun written(
        vararg phrases: String,
        on: String = "",
    ): String {
        val paper = Paper(on)
        val scribe = Scribe(paper)
        phrases.forEach { scribe.said(it) }
        return paper.text
    }

    @Test fun phrasesAreWrittenOneAfterTheOther() {
        assertEquals("Hi Dana. See you at eight.", written("Hi Dana.", "See you at eight."))
        assertEquals("Dear Sam, thanks for the draft.", written("thanks for the draft.", on = "Dear Sam,"))
        assertEquals("(see below)", written("see below)", on = "("))
        assertEquals("Hi there", written("there", on = "Hi "))
        assertEquals("42, then", written(", then", on = "42"))
    }

    @Test fun aPauseInTheMiddleOfASentenceLeavesNoTrace() {
        assertEquals("Text Dana that I'm running late and tell her to start", written("Text Dana that I'm running late and", "Tell her to start"))
        assertEquals("The consult on Nine West is taking longer than I thought.", written("The consult on Nine West.", "is taking longer than I thought."))
        assertEquals("a name stays a name", "I saw Dana", written("I saw", "Dana"))
        assertEquals("I think I can", written("I think", "I can"))
    }

    @Test fun aFullStopTheUserTypedStays() = assertEquals("See fig. is it clear", written("is it clear", on = "See fig."))

    @Test fun whatIsntFinishedYetIsOnlyShown() {
        val paper = Paper("Hi Dana,")
        val scribe = Scribe(paper)
        scribe.trying("see you")
        assertEquals(" see you", paper.trying)
        assertEquals("Hi Dana,", paper.text)
        scribe.said("see you at eight")
        assertEquals("", paper.trying)
        assertEquals("Hi Dana, see you at eight", paper.text)
    }

    @Test fun aFewWordsAloneAreCommands() {
        assertEquals(Said.Line(1), Dictated.read("New line."))
        assertEquals(Said.Line(2), Dictated.read("new paragraph"))
        for (said in listOf("Scratch that.", "delete that", "undo that")) assertEquals(said, Said.Undo, Dictated.read(said))
        for (said in listOf("stop dictation", "Done dictating.", "stop listening")) assertEquals(said, Said.Done, Dictated.read(said))
        for (said in listOf("She started a new line of therapy", "delete that order from Epic", "a new paragraph on dosing", "stop the infusion", "done")) assertEquals(said, Said.Words(said), Dictated.read(said))
    }

    @Test fun commandsDoWhatTheySay() {
        assertEquals("Hi Dana,\nthanks", written("Hi Dana,", "new line", "thanks"))
        assertEquals("One.\n\nTwo.", written("One.", "New paragraph.", "Two."))
        assertEquals("Hi Dana,", written("Hi Dana,", "see you at nine", "scratch that"))
        assertEquals("", written("Hi Dana,", "see you at nine", "scratch that", "scratch that"))
    }

    @Test fun whatTheUserChangedSinceIsLeftAlone() {
        val paper = Paper()
        val scribe = Scribe(paper)
        scribe.said("see you at nine")
        paper.text = "see you at ten"
        scribe.said("scratch that")
        assertEquals("see you at ten", paper.text)
    }

    @Test fun nothingHeardWritesNothing() = assertEquals("Hi", written("", " ", on = "Hi"))

    @Test fun passwordsAndNumbersArentDictated() {
        assertTrue(Dictating.takesWords(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertTrue(Dictating.takesWords(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT))
        for (kind in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) assertFalse(Dictating.takesWords(InputType.TYPE_CLASS_TEXT or kind))
        assertFalse(Dictating.takesWords(InputType.TYPE_CLASS_NUMBER))
        assertFalse("nothing to type into", Dictating.takesWords(InputType.TYPE_NULL))
    }
}
