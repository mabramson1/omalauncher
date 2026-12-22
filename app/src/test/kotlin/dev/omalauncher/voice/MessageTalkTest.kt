package dev.omalauncher.voice

import dev.omalauncher.voice.MessageTalk.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageTalkTest {
    private fun after(
        vararg said: String,
        canReply: Boolean = true,
    ): Step {
        val talk = MessageTalk(canReply)
        return said.map(talk::heard).last()
    }

    @Test fun nothingIsSentWithoutAYesToTheVeryWords() {
        for (said in listOf("Reply on my way.", "Reply. On my way.", "reply, on my way", "Tell him: on my way")) assertEquals(said, Step.Confirm("On my way"), after(said))
        assertEquals(Step.Send("On my way"), after("Reply on my way.", "Yes, send it."))
        assertEquals(Step.Send("I'm running late"), after("tell her I'm running late", "send it"))
        for (no in listOf("no", "", "wait, stop", "cancel", "don't send it", "never mind")) assertEquals(no, Step.NotSent, after("say yes please", no).let { if (it is Step.Confirm) after("say yes please", no, no) else it })
    }

    @Test fun anUnclearAnswerIsAskedOnceMoreThenDropped() {
        assertEquals(Step.Confirm("On my way"), after("reply on my way", "the clinic is on the left"))
        assertEquals(Step.NotSent, after("reply on my way", "the clinic is on the left", "and then right"))
    }

    @Test fun itAsksWhatToSay() {
        for (yes in listOf("yes", "Reply.", "yes, reply", "sure", "reply to her", "text her back")) assertEquals(yes, Step.AskWhat, after(yes))
        assertEquals(Step.Confirm("See you at 7, bring Sam"), after("yes", "see you at 7, bring Sam"))
        assertEquals(Step.End, after("yes", ""))
    }

    @Test fun theWordsCanChange() {
        assertEquals(Step.Confirm("See you at 8"), after("reply see you at 7", "no, make it see you at 8"))
        assertEquals(Step.Send("See you at 8"), after("reply see you at 7", "no, say see you at 8", "yes"))
    }

    @Test fun sayingNothingOrSomethingElseEndsIt() {
        for (said in listOf("", "no", "later", "ignore it", "okay", "I told him we'd go tomorrow")) assertEquals(said, Step.End, after(said))
        assertEquals(Step.Read, after("read it again"))
        assertEquals(Step.End, after("reply on my way", canReply = false))
    }
}
