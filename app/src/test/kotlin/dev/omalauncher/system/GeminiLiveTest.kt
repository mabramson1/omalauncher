package dev.omalauncher.system

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveTest {
    @Test fun askingToGoLiveIsHeard() {
        for (said in listOf("go live", "Let's talk live", "open Gemini Live please", "start live", "live with Gemini")) assertTrue(said, GeminiLive.ASKED.containsMatchIn(said))
        for (said in listOf("where do I live", "is the game live tonight", "deliver it")) assertFalse(said, GeminiLive.ASKED.containsMatchIn(said))
    }
}
