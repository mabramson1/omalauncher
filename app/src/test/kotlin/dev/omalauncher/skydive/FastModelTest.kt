package dev.omalauncher.skydive

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class FastModelTest {
    private val sent = ArrayList<JSONObject>()
    private var clock = 1_000L

    private fun model(vararg answers: Pair<Int, String>): FastModel {
        val left = answers.toMutableList()
        return FastModel({ "key" }, {
            val (code, body) = left.removeAt(0)
            object : HttpURLConnection(URL(it)) {
                private val out =
                    object : ByteArrayOutputStream() {
                        override fun close() {
                            sent += JSONObject(toString())
                        }
                    }

                override fun connect() = Unit

                override fun disconnect() = Unit

                override fun usingProxy() = false

                override fun getOutputStream() = out

                override fun getResponseCode() = code

                override fun getInputStream() = ByteArrayInputStream(body.toByteArray())

                override fun getErrorStream() = ByteArrayInputStream(body.toByteArray())
            }
        }, { clock })
    }

    private fun piece(text: String) = "event: step.delta\ndata: " + JSONObject().put("event_type", "step.delta").put("delta", JSONObject().put("type", "text").put("text", text)) + "\n\n"

    private fun FastModel.all(request: FastModel.Request = FastModel.Request("be quick", "goal")) = ArrayList<String>().also { out -> ask(request) { out += it } }

    @Test fun aLineIsPassedOnAsSoonAsItEnds() {
        val seen = ArrayList<String>()
        val body = piece("open You") + piece("Tube\ntap Sea") + "data: {\"event_type\":\"step.delta\",\"delta\":{\"type\":\"thought_summary\",\"text\":\"hmm\\n\"}}\n\n" + piece("rch\nenter")
        FastModel.lines(ByteArrayInputStream(body.toByteArray()), { true }, { seen += it })
        assertEquals(listOf("open YouTube", "tap Search", "enter"), seen)
    }

    @Test fun nothingIsKeptAtGoogleAndTheCostIsCounted() {
        val m = model(200 to piece("back") + "data: {\"event_type\":\"interaction.completed\",\"interaction\":{\"usage\":{\"total_input_tokens\":2000,\"total_output_tokens\":40}}}\n\ndata: [DONE]\n")
        assertEquals(listOf("back"), m.all())
        assertFalse(sent[0].getBoolean("store"))
        assertEquals("be quick", sent[0].getString("system_instruction"))
        assertEquals("minimal", sent[0].getJSONObject("generation_config").getString("thinking_level"))
        assertEquals(3_300L, m.takeSpent())
        assertEquals(0L, m.takeSpent())
    }

    @Test fun anUnknownModelGivesWayToTheNextForGood() {
        val m = model(404 to "{}", 200 to piece("home"), 200 to piece("home"))
        assertEquals(listOf("home"), m.all())
        m.all()
        assertEquals(listOf("gemini-helium", "gemini-3.5-flash-lite", "gemini-3.5-flash-lite"), sent.map { it.getString("model") })
    }

    @Test fun onlyTheFieldItDoesntKnowIsLeftOut() {
        val sharp = FastModel.Request("be quick", "goal", ByteArray(3), FastModel.Level.Sharp)
        val m = model(400 to "{\"error\":{\"message\":\"unknown field resolution\"}}", 200 to piece("home"), 200 to piece("home"))
        m.all(sharp)
        m.all(sharp)
        val picture = sent.map { it.getJSONArray("input").getJSONObject(1) }
        assertEquals("high", picture[0].getString("resolution"))
        for (later in 1..2) {
            assertFalse(picture[later].has("resolution"))
            assertEquals("medium", sent[later].getJSONObject("generation_config").getString("thinking_level"))
            assertEquals("be quick", sent[later].getString("system_instruction"))
        }
    }

    @Test fun aRefusalThatNamesNothingLeavesOutOneThingAtATime() {
        val no = 400 to "{\"error\":{\"message\":\"invalid argument\"}}"
        model(no, no, no, 200 to piece("home")).all()
        assertFalse(sent[1].getJSONObject("generation_config").has("thinking_level"))
        assertTrue(sent[1].getJSONObject("generation_config").has("max_output_tokens"))
        assertFalse(sent[2].has("generation_config"))
        assertTrue(sent[2].has("system_instruction"))
        assertTrue(sent[3].getJSONArray("input").getJSONObject(0).getString("text").startsWith("be quick"))
    }

    @Test fun aWrongKeyIsSaidAtOnce() {
        val e = assertThrows(FastModel.Refused::class.java) { model(400 to "{\"error\":{\"message\":\"API key not valid. Please pass a valid API key.\"}}").all() }
        assertTrue(e.message!!.startsWith("API key not valid"))
    }

    @Test fun thinkingHasRoomToFinishItsAnswer() {
        val m = model(200 to piece("home"))
        m.all(FastModel.Request("be quick", "goal", ByteArray(3), FastModel.Level.Sharp))
        assertTrue(sent[0].getJSONObject("generation_config").getInt("max_output_tokens") >= 8_000)
    }

    @Test fun aLimitedModelRestsAWhile() {
        val m = model(429 to "{}", 200 to piece("home"), 200 to piece("home"), 200 to piece("home"))
        m.all()
        assertTrue(m.limitedAt > 0)
        m.all()
        clock += 60_000
        m.all()
        assertEquals(listOf("gemini-helium", "gemini-3.5-flash-lite", "gemini-3.5-flash-lite", "gemini-helium"), sent.map { it.getString("model") })
    }

    @Test fun heliumIsAskedFirstAndOnlyAQuickStepSkipsTheThinking() {
        val m = model(200 to piece("home"), 200 to piece("home"))
        for (level in listOf(FastModel.Level.Quick, FastModel.Level.Sharp)) m.all(FastModel.Request("be quick", "goal", level = level))
        assertEquals(listOf("gemini-helium", "gemini-helium"), sent.map { it.getString("model") })
        assertEquals(listOf("minimal", "medium"), sent.map { it.getJSONObject("generation_config").getString("thinking_level") })
    }

    private fun slow(
        firstMs: Long,
        firstCode: Int = 200,
    ): FastModel {
        val n = java.util.concurrent.atomic.AtomicInteger()
        return FastModel({ "key" }, {
            val first = n.getAndIncrement() == 0
            object : HttpURLConnection(URL(it)) {
                @Volatile private var cut = false

                override fun connect() = Unit

                override fun disconnect() {
                    cut = true
                }

                override fun usingProxy() = false

                override fun getOutputStream() = ByteArrayOutputStream()

                override fun getResponseCode(): Int {
                    val until = System.currentTimeMillis() + if (first) firstMs else 10
                    while (System.currentTimeMillis() < until) if (cut) throw IOException("cut") else Thread.sleep(5)
                    return if (first) firstCode else 200
                }

                override fun getInputStream() = ByteArrayInputStream(piece(if (first) "slow" else "fast").toByteArray())

                override fun getErrorStream() = ByteArrayInputStream("{}".toByteArray())
            }
        }, hedgeMs = { 100 })
    }

    @Test fun aSecondModelIsAskedWhenTheFirstTakesTooLong() =
        runBlocking {
            val began = System.currentTimeMillis()
            val lines = slow(3_000).start(this, FastModel.Request("be quick", "goal"))
            assertEquals("fast", lines.next())
            assertEquals("gemini-3.5-flash-lite", lines.by)
            assertTrue(System.currentTimeMillis() - began < 1_500)
            assertEquals(null, lines.next())
        }

    @Test fun anAnswerInTimeAsksNobodyElse() =
        runBlocking {
            val lines = slow(20).start(this, FastModel.Request("be quick", "goal"))
            assertEquals("slow", lines.next())
            assertEquals(null, lines.next())
        }

    @Test fun ifTheFirstFailsLateTheSecondStillAnswers() =
        runBlocking {
            val lines = slow(180, 418).start(this, FastModel.Request("be quick", "goal"))
            assertEquals("fast", lines.next())
        }

    @Test fun stoppedNothingMoreComes() =
        runBlocking {
            val lines = slow(3_000).start(this, FastModel.Request("be quick", "goal"))
            lines.stop()
            assertEquals(null, lines.next())
        }

    @Test fun aBusyModelIsPassedOverForThisOnceOnly() {
        val m = model(503 to "{}", 200 to piece("home"), 200 to piece("back"))
        assertEquals(listOf("home"), m.all())
        assertEquals(listOf("back"), m.all())
        assertEquals(listOf("gemini-helium", "gemini-3.5-flash-lite", "gemini-helium"), sent.map { it.getString("model") })
    }

    @Test fun anAnswerThatBreaksEndsTheWaiting() =
        runBlocking {
            val lines = FastModel({ "key" }, { error("no such thing") }).start(this, FastModel.Request("be quick", "goal"))
            assertTrue(runCatching { lines.next() }.exceptionOrNull() is IOException)
        }

    @Test fun aUsedUpQuotaIsSaidPlainly() {
        val e = assertThrows(FastModel.Refused::class.java) { model(429 to "{}", 429 to "{\"error\":{\"message\":\"quota exceeded\"}}").all() }
        assertEquals("quota exceeded", e.message)
    }

    @Test fun theWebIsSearchedByGoogleAndEachSearchCounts() {
        val found = JSONObject("""{"steps":[{"type":"google_search_call","arguments":{"queries":["knicks score","knicks last night"]}},{"type":"google_search_result","result":[{"search_suggestions":"<div>x</div>"}]},{"type":"model_output","content":[{"type":"text","text":"The Knicks won, 110 to 98."}]}],"usage":{"total_input_tokens":1000,"total_output_tokens":20}}""")
        val m = model(200 to found.toString())
        assertEquals(listOf("The Knicks won, 110 to 98."), m.all(FastModel.Request("short", "who won", level = FastModel.Level.Web)))
        assertEquals("google_search", sent[0].getJSONArray("tools").getJSONObject(0).getString("type"))
        assertEquals("medium", sent[0].getJSONObject("generation_config").getString("thinking_level"))
        assertEquals(2, m.takeSearches())
        assertEquals(0, m.takeSearches())
    }

    @Test fun anyOtherRequestHasNoTools() {
        val m = model(200 to piece("back"))
        m.all()
        assertFalse(sent[0].has("tools"))
    }

    @Test fun theFirstSearchesOfAMonthAreFree() {
        assertEquals(0L, FastModel.searchCost(before = 0, searches = 3))
        assertEquals(0L, FastModel.searchCost(before = 4_990, searches = 10))
        assertEquals(28_000L, FastModel.searchCost(before = 4_998, searches = 4))
    }
}
