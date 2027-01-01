package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchingTest {
    @Test fun whatToTellTheUserAboutOnceItHappensIsKnown() {
        for (
            said in listOf(
                "Tell me when my Uber is two minutes away", "let me know when my food is here", "Can you let me know as soon as the Knicks game is over", "notify me when the price drops below 300 dollars", "warn me if my flight gets delayed",
                "keep an eye on my Uber", "watch my order and tell me when it's out for delivery", "ping me once Dana replies", "tell me when the driver arrives", "let me know if the score changes", "Tell me when it's my turn in the queue",
            )
        ) assertEquals(said, said.trim(), Watching.read(said))
    }

    @Test fun aQuestionAboutATimeIsntAWatch() {
        for (
            said in listOf(
                "tell me when my check out is", "tell me when the next meeting is", "Tell me when my flight is.", "let me know when my appointment was", "tell me when the store opens", "tell me what's on my screen", "when is my check out", "tell me if that's true",
                "watch YouTube", "let me know what you think", "open the watch app", "",
            )
        ) assertNull(said, Watching.read(said))
    }
}
