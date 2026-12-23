package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConcernTest {
    private fun text(
        said: String,
        top: Int,
        left: Int = 100,
    ) = ScreenNode("TextView", said, "", "", listOf(left, top, left + 400, top + 60))

    private fun field(
        said: String,
        label: String = "Message",
        res: String = "",
        focused: Boolean = false,
    ) = ScreenNode("EditText", said, "", res, listOf(0, 1800, 800, 1900), edit = true, focused = focused, label = label)

    private fun of(
        label: String,
        vararg nodes: ScreenNode,
    ) = Concern.of(label, ScreenView(ScreenApp("a.chat", "Chat"), 1000, 2000, keyboard = true, nodes = nodes.toList()))

    private fun Concern?.said() = listOf(this?.verb, this?.text, this?.to, this?.total, this?.asks)

    @Test fun aMessageIsReadBackWithWhoItGoesTo() {
        val c = of("Send SMS", ScreenNode("Button", "", "Back", "", listOf(0, 60, 90, 150), click = true), text("Dana Smith", 70), text("Active 5 min ago", 130), text("See you at 7", 900), field("Running late", focused = true))
        assertEquals(listOf("Send", "Running late", "Dana Smith", null, null), c.said())
        assertEquals("Running late", of("send what's typed", text("9:41", 10), text("Dana", 70), field("Running late")).let { it?.text })
    }

    @Test fun anEmailNamesTheAddressAndTheBodyNotTheSubject() {
        val c = of("Send", text("Compose", 70), field("dana@example.com", label = "To"), field("Lunch", label = "Subject", focused = true), field("Does noon work?", label = "Compose email"))
        assertEquals(listOf("Send", "Does noon work?", "dana@example.com", null, null), c.said())
    }

    @Test fun aPublicPostHasNoOneItGoesTo() {
        assertEquals(listOf("Post", "Hello world", null, null, null), of("Post", text("Dana", 70), field("Hello world", label = "What's happening?")).said())
    }

    @Test fun aSearchOrAPasswordIsNeverReadOut() {
        assertNull(of("Send", field("hunter2", label = "Password")))
        assertNull(of("Send", field("dana", label = "Search")))
        assertNull(of("Send", text("Chat", 70), field("")))
        assertNull(of("Send", ScreenNode("Button", "Photos", "", "", listOf(0, 0, 200, 200), click = true), field("")))
    }

    @Test fun anOrderSaysItsTotal() {
        val c = of("Place order", text("Subtotal", 1000), text("$38.00", 1000, 600), text("Order total", 1100), text("$42.10", 1100, 600))
        assertEquals(listOf("Place order", null, null, "$42.10", null), c.said())
        assertNull(of("Pay $42.10", text("Total: $42.10", 1100)))
        assertNull(of("Pay", text("Thanks", 1100)))
    }

    @Test fun whatADialogAsksComesAlong() {
        assertEquals(listOf("Delete", null, null, null, "Delete 3 photos?"), of("Delete", text("Delete 3 photos?", 900), ScreenNode("Button", "Delete", "", "", listOf(0, 1000, 200, 1100), click = true)).said())
        assertNull(of("Delete", text("Holiday", 900)))
    }

    @Test fun longOnesAreCutAndCantCloseTheirOwnQuotes() {
        val c = of("Send", text("Dana", 70), field("say “yes” (now)\n" + "word ".repeat(60)))!!
        assertEquals("say 'yes' 'now' word", c.text!!.take(20))
        assertEquals('…', c.text!!.last())
        assertEquals(true, c.text!!.length <= 111)
    }
}
