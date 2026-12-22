package dev.omalauncher.voice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSpeedTest {
    @Test fun theOldFastDefaultGivesWayAndAChosenSpeedStays() {
        assertEquals(1f, VoiceSession.savedRate(null))
        assertEquals(1f, VoiceSession.savedRate(JSONObject()))
        assertEquals(1f, VoiceSession.savedRate(JSONObject("""{"rate":1.25}""")))
        assertEquals(1.5f, VoiceSession.savedRate(JSONObject("""{"rate":1.5}""")))
        assertEquals(1.25f, VoiceSession.savedRate(JSONObject("""{"rate":1.25,"speed":1.25}""")))
        assertEquals(1f, VoiceSession.savedRate(JSONObject("""{"rate":9}""")))
    }

    @Test fun supertonicTalksAtAConversationsPaceWithoutStretching() {
        for (rate in listOf(0.8f, 1f)) {
            val (own, stretched) = SherpaVoice.spoken(rate)
            assertEquals(1f, stretched, 0f)
            assertTrue("$own", 210 * own in 130f..175f)
        }
        val (own, stretched) = SherpaVoice.spoken(1.5f)
        assertEquals(1f, own, 0f)
        assertEquals(1.23f, stretched, 0.01f)
    }

    @Test
    fun sendsByItselfUnlessToldNotTo() {
        assertEquals(2_000L, VoiceSession.savedSendAfter(null))
        assertEquals("0 was only the old default", 2_000L, VoiceSession.savedSendAfter(JSONObject("""{"sendAfter":0}""")))
        assertEquals(4_000L, VoiceSession.savedSendAfter(JSONObject("""{"sendAfter":4000}""")))
        assertEquals(0L, VoiceSession.savedSendAfter(JSONObject("""{"sendAfter":0,"sendWhenQuiet":0}""")))
        assertEquals(1_000L, VoiceSession.savedSendAfter(JSONObject("""{"sendAfter":1000,"sendWhenQuiet":1000}""")))
        assertEquals(2_000L, VoiceSession.savedSendAfter(JSONObject("""{"sendWhenQuiet":77}""")))
    }
}
