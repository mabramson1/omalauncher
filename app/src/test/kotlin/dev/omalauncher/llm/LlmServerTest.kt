package dev.omalauncher.llm

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class LlmServerTest {
    private var model: String? = "tiny"
    private val server =
        LlmServer(0, { "secret" }, { model }, { messages, _, onText ->
            val last = messages.getJSONObject(messages.length() - 1).getString("content")
            onText("echo: ")
            onText(last)
            "echo: $last"
        }).also { it.start() }

    @After fun stop() = server.stop()

    private fun call(
        path: String,
        body: JSONObject? = null,
        key: String? = "secret",
    ): Pair<Int, String> {
        val c = URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection
        if (key != null) c.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        return code to ((if (code < 400) c.inputStream else c.errorStream)?.use { String(it.readBytes()) }.orEmpty())
    }

    private fun ask(stream: Boolean = false) = JSONObject().put("model", "tiny").put("stream", stream).put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))

    @Test fun needsTheKey() {
        assertEquals(401, call("/v1/models", key = null).first)
        assertEquals(401, call("/v1/models", key = "nope").first)
        assertEquals(404, call("/v1/other").first)
    }

    @Test fun listsTheModel() {
        val (code, body) = call("/v1/models")
        assertEquals(200, code)
        assertEquals("tiny", JSONObject(body).getJSONArray("data").getJSONObject(0).getString("id"))
    }

    @Test fun answersAChat() {
        val (code, body) = call("/v1/chat/completions", ask())
        assertEquals(200, code)
        assertEquals("echo: hi", JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content"))
    }

    @Test fun streamsAChat() {
        val (code, body) = call("/v1/chat/completions", ask(stream = true))
        assertEquals(200, code)
        val events = body.split("\n\n").filter { it.startsWith("data: ") }.map { it.removePrefix("data: ") }
        assertEquals("[DONE]", events.last())
        val text = events.dropLast(1).map { JSONObject(it).getJSONArray("choices").getJSONObject(0).getJSONObject("delta").optString("content") }.joinToString("")
        assertEquals("echo: hi", text)
    }

    @Test fun saysWhenNoModelIsReady() {
        model = null
        val (code, body) = call("/v1/chat/completions", ask())
        assertEquals(503, code)
        assertTrue(body.contains("no local model"))
    }
}
