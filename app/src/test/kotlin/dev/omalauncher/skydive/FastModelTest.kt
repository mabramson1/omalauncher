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

    private fun model(vararg answers: Pair<Int, String>): FastModel {
        val left = answers.toMutableList()
        return FastModel({ "key" }) {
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
        }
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
        assertEquals(700L, m.takeSpent())
        assertEquals(0L, m.takeSpent())
    }

    @Test fun anUnknownModelGivesWayToTheNextAndAFieldItDoesntKnowIsLeftOut() {
        val m = model(404 to "{}", 400 to "{\"error\":{\"message\":\"unknown field\"}}", 200 to piece("home"), 200 to piece("home"))
        assertEquals(listOf("home"), m.all())
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.1-flash-lite"), sent.map { it.getString("model") })
        assertFalse(sent[2].has("system_instruction"))
        assertTrue(sent[2].getJSONArray("input").getJSONObject(0).getString("text").startsWith("be quick"))
        m.all(FastModel.Request("be quick", "goal", ByteArray(3), careful = true))
        assertEquals("gemini-helium", sent[3].getString("model"))
        assertEquals("image/jpeg", sent[3].getJSONArray("input").getJSONObject(1).getString("mime_type"))
    }

    @Test fun aBusyModelIsPassedOverForThisOnceOnly() {
        val m = model(503 to "{}", 200 to piece("home"), 200 to piece("back"))
        assertEquals(listOf("home"), m.all())
        assertEquals(listOf("back"), m.all())
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.5-flash-lite"), sent.map { it.getString("model") })
    }

    @Test fun anAnswerThatBreaksEndsTheWaiting() =
        runBlocking {
            val lines = FastModel({ "key" }) { error("no such thing") }.start(this, FastModel.Request("be quick", "goal"))
            assertTrue(runCatching { lines.next() }.exceptionOrNull() is IOException)
        }

    @Test fun aUsedUpQuotaIsSaidPlainly() {
        val e = assertThrows(FastModel.Refused::class.java) { model(429 to "{}", 429 to "{\"error\":{\"message\":\"quota exceeded\"}}").all() }
        assertEquals("quota exceeded", e.message)
    }
}
