package dev.omalauncher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLinkTest {
    @Test fun readsARequest() {
        val body = """{"text":"héllo"}"""
        val raw = "POST /api/clip?x=1&key=a%20b HTTP/1.1\r\nHost: 192.168.1.5:8123\r\nX-Token: abc\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body"
        val r = BrowserLink.read(raw.byteInputStream())!!
        assertEquals("POST", r.method)
        assertEquals("/api/clip", r.path)
        assertEquals("a b", r.query["key"])
        assertEquals("abc", r.headers["x-token"])
        assertEquals(body, r.body)
    }

    @Test fun refusesWhatItCantRead() {
        assertNull(BrowserLink.read("GET / HTTP/1.1\r\nHost: x\r\n".byteInputStream()))
        assertNull(BrowserLink.read("POST / HTTP/1.1\r\nContent-Length: 999999999\r\n\r\n".byteInputStream()))
        assertNull(BrowserLink.read(("GET / HTTP/1.1\r\nX: " + "a".repeat(20_000) + "\r\n\r\n").byteInputStream()))
    }

    @Test fun theCodeIsSixDigitsAsShown() {
        assertTrue(BrowserLink.sameCode("123 456", "123456"))
        assertTrue(BrowserLink.sameCode("123456", "123456"))
        assertFalse(BrowserLink.sameCode("12345", "123456"))
        assertFalse(BrowserLink.sameCode("", "123456"))
        assertFalse(BrowserLink.sameCode("123457", "123456"))
    }

    @Test fun pairingTriesAreLimited() {
        val a = BrowserLink.Attempts(5, 60_000)
        repeat(5) { assertTrue(a.allow(1_000L + it)) }
        assertFalse(a.allow(2_000))
        assertTrue(a.allow(62_000))
    }

    @Test fun answersCarryTheirLength() {
        val text = String(BrowserLink.json(401, BrowserLink.error("pair again")).bytes())
        assertTrue(text, text.startsWith("HTTP/1.1 401 Unauthorized\r\n"))
        assertTrue(text, text.contains("Content-Length: 22\r\n"))
        assertTrue(text, text.endsWith("\r\n\r\n{\"error\":\"pair again\"}"))
    }
}
