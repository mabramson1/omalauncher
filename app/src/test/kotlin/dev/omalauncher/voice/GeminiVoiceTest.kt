package dev.omalauncher.voice

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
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
import java.util.Base64

class GeminiVoiceTest {
    private class Answer(
        val code: Int,
        val body: String,
    )

    private val sent = ArrayList<JSONObject>()
    private var time = 0L

    private fun voice(vararg answers: Answer): GeminiVoice {
        val left = answers.toMutableList()
        return GeminiVoice({ "key" }, { time }) {
            val answer = left.removeAt(0)
            object : HttpURLConnection(URL(it)) {
                private val out = object : ByteArrayOutputStream() {
                    override fun close() {
                        sent += JSONObject(toString())
                    }
                }

                override fun connect() = Unit

                override fun disconnect() = Unit

                override fun usingProxy() = false

                override fun getOutputStream() = out

                override fun getResponseCode() = answer.code

                override fun getInputStream() = ByteArrayInputStream(answer.body.toByteArray())

                override fun getErrorStream() = ByteArrayInputStream(answer.body.toByteArray())
            }
        }
    }

    private fun base64(vararg bytes: Int) = Base64.getEncoder().encodeToString(ByteArray(bytes.size) { bytes[it].toByte() })

    private fun delta(vararg bytes: Int) = "event: step.delta\ndata: {\"event_type\":\"step.delta\",\"delta\":{\"type\":\"audio\",\"data\":\"${base64(*bytes)}\"}}\n\n"

    private fun GeminiVoice.all(wanted: () -> Boolean = { true }): List<Float> = ArrayList<Float>().also { out -> read("Hello.", "Kore", wanted) { out += it.toList() } }

    @Test fun joinsSamplesCutBetweenChunks() {
        val heard = voice(Answer(200, delta(0, 0x40, 0) + delta(0xc0, 0, 0) + "data: [DONE]\n")).all()
        assertArrayEquals(floatArrayOf(0.5f, -0.5f, 0f), heard.toFloatArray(), 1e-4f)
        assertEquals("Kore", sent[0].getJSONObject("generation_config").getJSONArray("speech_config").getJSONObject(0).getString("voice"))
        assertFalse("nothing is kept at Google", sent[0].getBoolean("store"))
    }

    @Test fun readsAWholeAnswerWithAWavHeader() {
        val wav = "RIFF".map { it.code } + listOf(0, 0, 0, 0) + "WAVE".map { it.code } + "fmt ".map { it.code } + listOf(2, 0, 0, 0, 1, 1) + "data".map { it.code } + listOf(2, 0, 0, 0, 0, 0x40)
        val body = "{\"steps\":[{\"type\":\"model_output\",\"content\":[{\"type\":\"audio\",\"data\":\"${base64(*wav.toIntArray())}\"}]}]}"
        assertEquals(listOf(0.5f), voice(Answer(200, body)).all())
    }

    @Test fun triesTheNextModelWhenOneIsGone() {
        voice(Answer(404, "{\"error\":{\"message\":\"no such model\"}}"), Answer(200, delta(0, 0))).all()
        assertEquals(GeminiVoice.MODELS.take(2), sent.map { it.getString("model") })
    }

    @Test fun restsAfterARefusal() {
        val v = voice(Answer(429, "{\"error\":{\"message\":\"quota\"}}"), Answer(200, delta(0, 0)))
        assertEquals("quota", assertThrows(IOException::class.java) { v.all() }.message)
        assertThrows(IOException::class.java) { v.all() }
        assertEquals("it didn't ask while resting", 1, sent.size)
        time += 10 * 60_000L
        assertEquals(1, v.all().size)
    }

    @Test fun aNewKeyIsTriedAtOnce() {
        val v = voice(Answer(403, "{}"), Answer(200, delta(0, 0)))
        assertThrows(IOException::class.java) { v.all() }
        v.retry()
        assertEquals(1, v.all().size)
    }

    @Test fun anErrorInTheStreamIsAFailure() {
        assertThrows(IOException::class.java) { voice(Answer(200, "data: {\"error\":{\"message\":\"overloaded\"}}\n")).all() }
        assertThrows(IOException::class.java) { voice(Answer(200, "data: {\"event_type\":\"interaction.complete\"}\n")).all() }
    }

    @Test fun stopsWhenNoLongerWanted() {
        var left = 1
        assertTrue(voice(Answer(200, delta(0, 0) + delta(0, 0) + delta(0, 0))).all { left-- > 0 }.isEmpty())
    }
}
