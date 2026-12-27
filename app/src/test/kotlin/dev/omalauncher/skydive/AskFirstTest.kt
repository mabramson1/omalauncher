package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskFirstTest {
    private fun node(
        text: String,
        res: String = "",
        bounds: List<Int> = listOf(0, 0, 100, 100),
        edit: Boolean = false,
        focused: Boolean = false,
    ) = ScreenNode(if (edit) "EditText" else "Button", text, "", res, bounds, click = !edit, edit = edit, focused = focused)

    private fun view(vararg nodes: ScreenNode) = ScreenView(ScreenApp("a.b", "Chat"), 1000, 2000, keyboard = false, nodes = nodes.toList(), ids = nodes.indices.map { it + 10 })

    @Test fun onlyAClearYesCounts() {
        for (yes in listOf("yes", "Yeah, go ahead", "send it", "sure", "ok", "yes please", "do it", "yes, stop asking me", "yes and don't ask again", "I already said yes", "yeah no problem", "ok yes do it already", "Yes. Yes, go ahead.", "stop asking", "sure, why not", "okay, send it to Dana")) assertTrue(yes, AskFirst.saidYes(yes))
        for (no in listOf("no, don't send it", "don't do it", "ok wait, not yet", "I'm not sure", "yes, actually no", "send it later, not now", "what does it say", "", "okay, how much is it", "yes but change the time", "sure, only if it's free", "ok what does that cost?")) assertFalse(no, AskFirst.saidYes(no))
        for (no in listOf("no", "No, don't send it", "wait", "not yet", "cancel")) assertTrue(no, AskFirst.saidNo(no))
    }

    @Test fun buttonsThatCantBeTakenBackAreRisky() {
        for (label in listOf("Send", "Send SMS", "Delete message", "Place order", "Pay now", "Confirm", "Publish", "Call", "Uninstall", "Post")) assertTrue(label, AskFirst.risky(label))
        for (label in listOf("Search", "Settings", "Back", "Sender info", "Order history", "Post office", "Facebook", "Your Amazon order has shipped and arrives on Tuesday", "Call history", "Message")) assertFalse(label, AskFirst.risky(label))
    }

    @Test fun aButtonIsKnownByItsNumberItsPlaceItsTextOrItsId() {
        val v = view(node("Hello"), node("Send", bounds = listOf(800, 1800, 1000, 2000)), node("", res = "btn_delete"))
        assertNull(AskFirst.risk(listOf("tap", "10"), v))
        assertEquals("Send", AskFirst.risk(listOf("tap", "11"), v))
        assertEquals("Send", AskFirst.risk(listOf("tap", "90%", "95%"), v))
        assertEquals("Send", AskFirst.risk(listOf("tap", "text", "Send"), v))
        assertEquals("btn delete", AskFirst.risk(listOf("tap", "12"), v))
    }

    @Test fun aKeyThatPressesTheFocusedButtonIsAPressToo() {
        val pay = view(node("Total $12"), node("Pay now", focused = true))
        for (step in listOf(listOf("enter"), listOf("key", "enter"), listOf("key", "space"), listOf("key", "Space"), listOf("do", "key space"))) assertEquals(step.toString(), "Pay now", AskFirst.risk(step, pay))
        for (step in listOf(listOf("key", "tab"), listOf("key", "down"))) assertNull(step.toString(), AskFirst.risk(step, pay))
        val back = view(node("Back", focused = true), node("Pay now"))
        for (step in listOf(listOf("enter"), listOf("key", "enter"), listOf("key", "space"))) assertNull(step.toString(), AskFirst.risk(step, back))
        assertNull("a space in a message only types", AskFirst.risk(listOf("key", "space"), view(node("Message", edit = true, focused = true), node("Send"))))
        assertEquals("run checkout", AskFirst.risk(listOf("run", "checkout"), back) { listOf(listOf("key", "tab"), listOf("key", "space")) })
        assertFalse(AskFirst.mayRepeat(listOf(listOf("open", "Shop"), listOf("key", "space"))))
    }

    @Test fun chainsSavedTasksAndEnterAreCheckedToo() {
        val chat = view(node("Message", res = "compose_text", edit = true, focused = true), node("Send"))
        assertEquals("Send", AskFirst.risk(listOf("do", "tap Message", "tap Send"), chat))
        assertEquals("send what's typed", AskFirst.risk(listOf("key", "enter"), chat))
        assertEquals("send what's typed", AskFirst.risk(listOf("enter"), chat))
        assertNull(AskFirst.risk(listOf("key", "enter"), view(node("Search here", edit = true, focused = true), node("Send"))))
        assertEquals("run morning text", AskFirst.risk(listOf("run", "morning text"), chat) { listOf(listOf("open", "Messages"), listOf("tap", "text", "Send")) })
        assertNull(AskFirst.risk(listOf("run", "wifi"), chat) { listOf(listOf("open", "Settings"), listOf("tap", "text", "Wi-Fi")) })
    }
}
