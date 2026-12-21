package dev.omalauncher.llm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class LlmHttpTest {
    private fun req(text: String) = LlmHttp.read(ByteArrayInputStream(text.toByteArray()))

    @Test fun readsARequest() {
        val r = req("POST /v1/chat/completions?x=1 HTTP/1.1\r\nAuthorization: Bearer k1\r\nContent-Length: 2\r\n\r\n{}")!!
        assertEquals("POST", r.method)
        assertEquals("/v1/chat/completions", r.path)
        assertEquals("{}", String(r.body))
        assertTrue(LlmHttp.authorized(r, "k1"))
        assertFalse(LlmHttp.authorized(r, "k2"))
        assertNull(req(""))
    }

    @Test(expected = IOException::class)
    fun refusesAHugeBody() {
        req("POST / HTTP/1.1\r\nContent-Length: ${LlmHttp.MAX_BODY + 1}\r\n\r\n")
    }

    @Test fun flattensMessages() {
        val body =
            JSONObject().put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "developer").put("content", "be brief"))
                    .put(JSONObject().put("role", "user").put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "hi")).put(JSONObject().put("type", "image_url")))),
            )
        val m = LlmHttp.messages(body)
        assertEquals("system", m.getJSONObject(0).getString("role"))
        assertEquals("hi", m.getJSONObject(1).getString("content"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun needsMessages() {
        LlmHttp.messages(JSONObject().put("messages", JSONArray()))
    }

    @Test fun clampsMaxTokens() {
        assertEquals(LlmHttp.DEFAULT_MAX_TOKENS, LlmHttp.maxTokens(JSONObject()))
        assertEquals(LlmHttp.MAX_TOKENS, LlmHttp.maxTokens(JSONObject().put("max_tokens", 100000)))
        assertEquals(64, LlmHttp.maxTokens(JSONObject().put("max_tokens", 10).put("max_completion_tokens", 64)))
    }

    @Test fun holdsBackAnUnfinishedCharacter() {
        val e = "é".toByteArray()
        val euro = "€".toByteArray()
        assertEquals(1, LlmHttp.completeUtf8("a".toByteArray()))
        assertEquals(3, LlmHttp.completeUtf8("a".toByteArray() + e))
        assertEquals(1, LlmHttp.completeUtf8("a".toByteArray() + e.copyOf(1)))
        assertEquals(1, LlmHttp.completeUtf8("a".toByteArray() + euro.copyOf(2)))
        assertEquals(4, LlmHttp.completeUtf8("a".toByteArray() + euro))
        assertEquals(0, LlmHttp.completeUtf8(ByteArray(0)))
    }
}
