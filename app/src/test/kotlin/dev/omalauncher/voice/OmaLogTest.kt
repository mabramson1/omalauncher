package dev.omalauncher.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OmaLogTest {
    private var time = 1_000L
    private val log = OmaLog({ time }) { "12:00:00" }

    @Test fun saysHowLongEachPartTook() {
        log.asked("what's next", typed = false)
        time += 400
        log.sign()
        time += 600
        log.wrote()
        time += 500
        log.sounded()
        log.sounded()
        time += 1_500
        log.ended("done")
        val text = log.text("phone")
        for (line in listOf("agent starts after you: 1×, typically 0.4 s", "first words after you: 1×, typically 1.0 s", "first sound after you: 1×, typically 1.5 s", "whole answer: 1×, typically 3.0 s", "you: what's next", "+3.0 s  done")) assertTrue(line, text.contains(line))
    }

    @Test fun saysWhichModelAnswered() {
        log.asked("what's next", typed = false)
        log.sign("gemini-helium-low")
        assertTrue(log.text("").contains("the agent started, on gemini-helium-low"))
    }

    @Test fun typedWordsStayOut() {
        log.asked("my password is hunter2", typed = true)
        assertFalse(log.text("").contains("hunter2"))
        assertTrue(log.text("").contains("you typed 22 letters"))
    }

    @Test fun nothingAskedNothingTimed() {
        log.sign()
        log.sounded()
        log.ended("done")
        assertTrue(log.empty)
    }
}
