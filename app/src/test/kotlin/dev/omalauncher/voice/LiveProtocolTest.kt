package dev.omalauncher.voice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveProtocolTest {
    @Test fun theSetupAsksForSpeechToolsAndALongSession() {
        val setup = JSONObject(LiveProtocol.setup("gemini-live-1", "be brief", "h1")).getJSONObject("setup")
        assertEquals("models/gemini-live-1", setup.getString("model"))
        assertEquals("AUDIO", setup.getJSONObject("generationConfig").getJSONArray("responseModalities").getString(0))
        assertEquals("h1", setup.getJSONObject("sessionResumption").getString("handle"))
        assertTrue(setup.getJSONObject("contextWindowCompression").getInt("triggerTokens") > setup.getJSONObject("contextWindowCompression").getJSONObject("slidingWindow").getInt("targetTokens"))
        assertFalse(JSONObject(LiveProtocol.setup("m", "i", null, plain = true)).getJSONObject("setup").getJSONObject("contextWindowCompression").has("triggerTokens"))
        val names = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("name") } }
        assertTrue(names.containsAll(listOf("read_screen", "tap", "type_text", "steps", "draw", LiveProtocol.DO_IT)))
        assertFalse(JSONObject(LiveProtocol.setup("m", "x", null)).getJSONObject("setup").getJSONObject("sessionResumption").has("handle"))
    }

    @Test fun aChosenVoiceAndLanguageGoInTheSpeechConfig() {
        val speech = JSONObject(LiveProtocol.setup("m", "x", null, "Kore", "de-DE")).getJSONObject("setup").getJSONObject("generationConfig").getJSONObject("speechConfig")
        assertEquals("Kore", speech.getJSONObject("voiceConfig").getJSONObject("prebuiltVoiceConfig").getString("voiceName"))
        assertEquals("de-DE", speech.getString("languageCode"))
        assertFalse(JSONObject(LiveProtocol.setup("m", "x", null)).getJSONObject("setup").getJSONObject("generationConfig").has("speechConfig"))
    }

    @Test fun aShortLivedTokenIsAskedForOnceAndUsedInsteadOfTheKey() {
        val request = JSONObject(LiveProtocol.tokenRequest(0L))
        assertEquals(1, request.getInt("uses"))
        assertEquals("1970-01-01T00:30:00Z", request.getString("expireTime"))
        assertEquals("1970-01-01T00:01:00Z", request.getString("newSessionExpireTime"))
        assertEquals("auth_tokens/abc", LiveProtocol.tokenName("""{"name":"auth_tokens/abc"}"""))
        assertEquals(null, LiveProtocol.tokenName("{}"))
        assertTrue(LiveProtocol.tokenUrl("auth_tokens/abc").endsWith("Constrained?access_token=auth_tokens%2Fabc"))
    }

    @Test fun googlesErrorMessageIsWhatTheKeyCheckShows() {
        assertEquals("API key not valid. Please pass a valid API key.", LiveProtocol.errorOf("""{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""))
        assertEquals(null, LiveProtocol.errorOf("<html>"))
    }

    @Test fun anHourOfListeningWithAFrameASecondAndTenMinutesOfSpeechAddsUpByTheMinute() {
        assertEquals(0.005 * 60 + 0.015 * 60 + 0.018 * 10, LiveProtocol.cost(3_600_000, 3_600, 600_000), 1e-9)
    }

    @Test fun inputGoesAsRealtimeAudioAndVideo() {
        assertEquals("audio/pcm;rate=16000", JSONObject(LiveProtocol.audio("AA")).getJSONObject("realtimeInput").getJSONObject("audio").getString("mimeType"))
        assertEquals("image/jpeg", JSONObject(LiveProtocol.frame("BB")).getJSONObject("realtimeInput").getJSONObject("video").getString("mimeType"))
        val answer = JSONObject(LiveProtocol.answer("c1", "tap", JSONObject().put("result", "ok"))).getJSONObject("toolResponse").getJSONArray("functionResponses").getJSONObject(0)
        assertEquals("c1", answer.getString("id"))
        assertEquals("ok", answer.getJSONObject("response").getString("result"))
    }

    @Test fun whatTheServerSaysBecomesEvents() {
        assertEquals(listOf(LiveEvent.Ready), LiveProtocol.read("""{"setupComplete":{}}"""))
        assertEquals(
            listOf(LiveEvent.Heard("open maps"), LiveEvent.Audio("UklG"), LiveEvent.Said("Sure"), LiveEvent.TurnDone),
            LiveProtocol.read("""{"serverContent":{"inputTranscription":{"text":"open maps"},"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"UklG"}}]},"outputTranscription":{"text":"Sure"},"turnComplete":true}}"""),
        )
        assertEquals(listOf(LiveEvent.Interrupted), LiveProtocol.read("""{"serverContent":{"interrupted":true}}"""))
        val call = LiveProtocol.read("""{"toolCall":{"functionCalls":[{"id":"x","name":"tap","args":{"target":"3"}}]}}""").single() as LiveEvent.Call
        assertEquals("3", call.args.getString("target"))
        assertEquals(listOf(LiveEvent.Cancelled(listOf("x"))), LiveProtocol.read("""{"toolCallCancellation":{"ids":["x"]}}"""))
        assertEquals(listOf(LiveEvent.GoingAway), LiveProtocol.read("""{"goAway":{"timeLeft":"10s"}}"""))
        assertEquals(listOf(LiveEvent.Resumable("h2")), LiveProtocol.read("""{"sessionResumptionUpdate":{"newHandle":"h2","resumable":true}}"""))
        assertTrue(LiveProtocol.read("""{"sessionResumptionUpdate":{"resumable":false}}""").isEmpty())
        assertTrue(LiveProtocol.read("not json").isEmpty())
    }

    @Test fun toolsBlockSoSpeakingOverThemStopsThem() {
        fun tools(plain: Boolean) = JSONObject(LiveProtocol.setup("m", "x", null, plain = plain)).getJSONObject("setup").let { it to it.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(2) }
        val (setup, tap) = tools(plain = false)
        assertEquals("BLOCKING", tap.getString("behavior"))
        assertEquals(500, setup.getJSONObject("realtimeInputConfig").getJSONObject("automaticActivityDetection").getInt("silenceDurationMs"))
        val (bare, plainTap) = tools(plain = true)
        assertFalse(plainTap.has("behavior"))
        assertFalse(bare.has("realtimeInputConfig"))
        assertTrue(JSONObject(LiveProtocol.audioPaused()).getJSONObject("realtimeInput").getBoolean("audioStreamEnd"))
    }

    @Test fun omaIsOfferedOnlyWhenTheresAnAgent() {
        fun names(oma: Boolean) = JSONObject(LiveProtocol.setup("m", "x", null, oma = oma)).getJSONObject("setup").getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").let { all -> (0 until all.length()).map { all.getJSONObject(it).getString("name") } }
        assertTrue(LiveProtocol.ASK_OMA in names(true))
        assertFalse(LiveProtocol.ASK_OMA in names(false))
    }

    @Test fun aFailedConnectionNeverShowsTheKey() {
        val shown = LiveProtocol.withoutSecrets("HTTP 403 for ${LiveProtocol.url("AIzaSecret")}: Forbidden, or ${LiveProtocol.tokenUrl("auth_tokens/abc")}")
        assertFalse(shown, "AIzaSecret" in shown || "abc" in shown)
        assertTrue(shown, shown.startsWith("HTTP 403 for wss://"))
    }

    @Test fun theVoiceGoesToAHeadsetBeforeTheSpeaker() {
        val earpiece = 1
        val speaker = 2
        val bluetooth = 7
        val a2dp = 8
        assertEquals(bluetooth, LiveAudio.pick(listOf(earpiece, speaker, bluetooth, a2dp)))
        assertEquals(speaker, LiveAudio.pick(listOf(earpiece, speaker)))
        assertEquals(null, LiveAudio.pick(listOf(earpiece)))
    }

    @Test fun aTurnCostsWhatItsTokensCost() {
        fun cost(json: String) = (LiveProtocol.read(json).single() as LiveEvent.Used).dollars * 1e6
        assertEquals(25 * 0.75 + 25 * 12, cost("""{"usageMetadata":{"promptTokenCount":25,"responseTokenCount":25}}"""), 0.01)
        assertEquals(2407 * 0.75 + 100 * 3.0 + 10 * 12.0, cost("""{"usageMetadata":{"promptTokenCount":25,"responseTokenCount":10,"promptTokensDetails":[{"modality":"TEXT","tokenCount":2407},{"modality":"AUDIO","tokenCount":100}]}}"""), 0.01)
        assertEquals(1000 * 1.0 + 9000 * 0.05, cost("""{"usageMetadata":{"promptTokenCount":10000,"cachedContentTokenCount":9000,"promptTokensDetails":[{"modality":"VIDEO","tokenCount":10000}],"cacheTokensDetails":[{"modality":"VIDEO","tokenCount":9000}]}}"""), 0.01)
    }
}
