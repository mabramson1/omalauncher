package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionTest {
    @Test fun whatPutsTheLastRequestRightIsKnown() {
        for (
            said in listOf(
                "No, I meant Sam, not Dana", "no not that one the other one", "actually make it two", "I said Madison not Medicine", "that's not what I said", "that's not what I asked", "Wait, I meant tomorrow", "sorry, eight fifteen not eight fifty",
                "make that a large", "change it to Friday", "no, the blue one", "I mean the other Sam", "scratch that, text Dana", "correction, nine west", "not Dana, Sam", "wrong one, go back to the list", "you got that wrong", "you misheard me",
            )
        ) assertTrue(said, Correction.corrects(said))
    }

    @Test fun anythingElseIsARequestOfItsOwn() {
        for (said in listOf("no", "no thanks", "nope", "when is my check out", "note that Sam called", "text Dana I said hi", "open Notion", "nobody texted me", "wait", "sorry", "make a reservation", "change my wallpaper", "what did I say", "")) assertFalse(said, Correction.corrects(said))
    }

    @Test fun aCorrectionGoesToWhoeverTookTheRequest() {
        assertEquals(true, Correction.forTheHands("no, I meant Sam", handsAt = 50_000, omaAt = 10_000, now = 70_000))
        assertEquals(false, Correction.forTheHands("no, I meant Sam", handsAt = 10_000, omaAt = 50_000, now = 70_000))
        assertEquals("that was long ago", false, Correction.forTheHands("no, I meant Sam", handsAt = 50_000, omaAt = 10_000, now = 900_000))
        assertNull(Correction.forTheHands("open Maps", handsAt = 50_000, omaAt = 10_000, now = 70_000))
    }
}
