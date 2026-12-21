package dev.omalauncher.skydive

import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveLogTest {
    @Test fun theLogSumsUpWhereTheTimeWent() {
        var now = 1_000L
        val log = SkydiveLog { now }
        log.start("connecting")
        log.userSpoke("open maps")
        now += 700
        log.replied("action")
        log.called("open_app {\"name\":\"Maps\"}")
        now += 300
        log.acted("open_app", 300)
        now += 500
        log.called("tap {\"target\":\"3\"}")
        log.quick("back", 90)
        val text = log.text()
        assertTrue(text, "first reply after you spoke: 1×, typically 700 ms" in text)
        assertTrue(text, "Gemini deciding between steps: 1×, typically 500 ms" in text)
        assertTrue(text, "phone doing a step: 1×, typically 300 ms" in text)
        assertTrue(text, "instant commands: 1" in text)
        assertTrue(text, "0:01.0  asked: open_app" in text || "0:00.7  asked: open_app" in text)
    }
}
