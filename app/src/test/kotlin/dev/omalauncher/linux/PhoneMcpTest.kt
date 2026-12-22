package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.runtime.PhoneSms
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneMcpTest {
    private val asked = ArrayList<List<String>>()
    private var game = false
    private val mcp =
        PhoneMcp(
            "1.20.0.4",
            read = { source -> if (source == "battery") PhoneBridge.Answer.Ok(Obj(mapOf("level" to Str("80")))) else PhoneBridge.Answer.Usage("android: one of ...") },
            act = { words ->
                asked += words
                PhoneBridge.Answer.Ok(null)
            },
            texts = { words ->
                asked += listOf("texts") + words
                PhoneBridge.Answer.Ok(null)
            },
            calls = { count ->
                asked += listOfNotNull("calls", count)
                PhoneBridge.Answer.Ok(null)
            },
            screen = { words ->
                asked += listOf("screen") + words
                when {
                    words.isEmpty() && game -> PhoneBridge.Answer.Error("Game lists nothing in the window in front; `omalauncher screen shot` shows it")
                    words.isEmpty() -> PhoneBridge.Answer.OkJson("{\"app\":\"Chat\"}")
                    words.first() == "shot" -> PhoneBridge.Answer.Ok(Obj(mapOf("path" to Str("/tmp/s.jpg"))), ScreenShot(byteArrayOf(1, 2, 3), 1080, 2400, "image/jpeg"))
                    else -> PhoneBridge.Answer.Ok(null)
                }
            },
        )

    private fun call(line: String) = runBlocking { mcp.handle(line) }?.let { Json.write(it) }.orEmpty()

    @Test fun introducesItselfAndListsItsTools() {
        assertTrue(call("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""").contains("\"name\":\"omalauncher-phone\""))
        val tools = runBlocking { mcp.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""") } as Obj
        val names = (((tools.fields["result"] as Obj).fields["tools"] as Lst).items).map { ((it as Obj).fields["name"] as Str).v }
        assertTrue(names.containsAll(listOf("phone_notifications", "phone_send_text", "phone_do")))
        assertNull("a notification gets no answer", runBlocking { mcp.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""") })
    }

    @Test fun toolsGoThroughTheBridge() {
        assertTrue(call("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"phone_read","arguments":{"source":"battery"}}}""").contains("level"))
        call("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"phone_send_text","arguments":{"to":"+12125550147","text":"running late"}}}""")
        call("""{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"phone_do","arguments":{"action":"torch","args":[true]}}}""")
        assertEquals(listOf(listOf("sms", "send", "+12125550147", "running late"), listOf("torch", "true")), asked)
        assertTrue(call("""{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"phone_read","arguments":{"source":"x"}}}""").contains("\"isError\":true"))
        assertTrue(call("""{"jsonrpc":"2.0","id":7,"method":"nope"}""").contains("-32601"))
    }

    @Test fun textsAndCallsTakeALimit() {
        call("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"phone_texts","arguments":{"limit":5}}}""")
        call("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"phone_calls","arguments":{}}}""")
        assertEquals(listOf(listOf("texts", "5"), listOf("calls")), asked)
    }

    @Test fun onlyAPhoneNumberIsTexted() {
        assertEquals("+1 (212) 555-0147", PhoneSms.numberOf(" +1 (212) 555-0147 "))
        for (no in listOf("", "Dana", "12", "+1212x", "tel:555")) assertNull(no, PhoneSms.numberOf(no))
    }

    @Test fun theScreenIsAToolToo() {
        assertTrue(call("""{"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"phone_screen","arguments":{}}}""").contains("\"isError\":false"))
        call("""{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"phone_screen_act","arguments":{"action":"tap","args":["Send"]}}}""")
        call("""{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{"name":"phone_task","arguments":{"name":"coffee"}}}""")
        assertEquals(listOf(listOf("screen"), listOf("screen", "tap", "Send"), listOf("screen", "run", "coffee")), asked)
    }

    @Test fun aShotComesBackAsAPicture() {
        val out = call("""{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"phone_screen_act","arguments":{"action":"shot"}}}""")
        assertTrue(out, out.contains("{\"type\":\"image\",\"data\":\"AQID\",\"mimeType\":\"image/jpeg\"}"))
    }

    @Test fun readingAGameGivesItsPicture() {
        game = true
        val out = call("""{"jsonrpc":"2.0","id":12,"method":"tools/call","params":{"name":"phone_screen","arguments":{}}}""")
        assertTrue(out, out.contains("\"mimeType\":\"image/jpeg\""))
        assertEquals(listOf(listOf("screen"), listOf("screen", "shot")), asked)
    }

    @Test fun setupAddsAndRemovesIt() {
        assertTrue(McpSetup.command(true).contains("claude mcp add --scope user phone -- omalauncher mcp"))
        assertTrue(McpSetup.command(true).contains("[mcp_servers.phone]"))
        assertTrue(McpSetup.command(false).contains("claude mcp remove --scope user phone"))
        assertTrue(McpSetup.command(true).contains("grok mcp add phone -- omalauncher mcp"))
        assertTrue(McpSetup.command(true).contains("agy mcp add phone omalauncher mcp"))
        assertTrue(McpSetup.command(false).contains("agy mcp remove phone"))
    }

    @Test fun cursorsFileKeepsItsOtherServers() {
        val fresh = McpSetup.mcpServersJson(null, true)!!
        assertEquals("""{"mcpServers":{"phone":{"command":"omalauncher","args":["mcp"]}}}""", fresh)
        assertNull("already there", McpSetup.mcpServersJson(fresh, true))
        val theirs = """{"mcpServers":{"github":{"command":"npx","args":["gh"]}},"x":1}"""
        val both = McpSetup.mcpServersJson(theirs, true)!!
        assertTrue(both, both.contains("github") && both.contains("phone") && both.contains("\"x\":1"))
        assertEquals("""{"mcpServers":{"github":{"command":"npx","args":["gh"]}},"x":1}""", McpSetup.mcpServersJson(both, false))
        assertNull("nothing to remove", McpSetup.mcpServersJson(null, false))
        assertNull("not JSON is left alone", McpSetup.mcpServersJson("{oops", true))
    }
}
