package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenKey
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenPlace
import dev.omalauncher.linux.ScreenReveal
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.ScrollWay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandsTest {
    private class Phone : ScreenControl {
        val done = ArrayList<String>()
        var slow = 0
        var soon = 0
        var nodes =
            listOf(
                ScreenNode("EditText", "", "Message", "compose", listOf(0, 1800, 800, 2000), edit = true, focused = true),
                ScreenNode("Button", "Send", "", "send", listOf(800, 1800, 1000, 2000), click = true),
                ScreenNode("Button", "Photos", "", "", listOf(0, 0, 200, 200), click = true),
                ScreenNode("TextView", "See you at 7", "", "", listOf(0, 400, 900, 500)),
            )
        private val app = ScreenApp("a.chat", "Chat")

        override fun locked() = false

        override suspend fun aside() = Unit

        override suspend fun read() = ScreenView(app, 1000, 2000, keyboard = false, nodes = nodes)

        override fun hidden(): String? = null

        override fun size() = 1000 to 2000

        override fun front() = app

        override suspend fun shot() = null

        override fun nodeApp(id: Int) = app.takeIf { id in nodes.indices }

        override fun appAt(
            x: Int,
            y: Int,
        ) = app

        override suspend fun inputApp() = app

        override suspend fun tap(id: Int) = done.add("tap $id")

        override suspend fun tap(
            x: Int,
            y: Int,
        ) = done.add("tap $x $y")

        override suspend fun hold(id: Int) = done.add("hold $id")

        override suspend fun hold(
            x: Int,
            y: Int,
        ) = done.add("hold $x $y")

        override suspend fun open(target: String): String? = null.also { done += "open $target" }

        override fun scrollApp(id: Int?) = app

        override suspend fun scroll(
            id: Int?,
            way: ScrollWay,
        ) = done.add("scroll $way")

        override fun reveal(text: String) = ScreenReveal.NotListed

        override fun field(id: Int) = nodes[id].edit

        override fun focused(id: Int) = nodes[id].focused

        override suspend fun swipe(
            from: Pair<Int, Int>,
            to: Pair<Int, Int>,
            ms: Long,
        ) = done.add("swipe")

        override fun type(text: String) = done.add("type $text")

        override fun fill(text: String) = done.add("fill $text")

        override fun key(key: ScreenKey) = done.add("key $key")

        override suspend fun zoom(
            into: Boolean,
            x: Int,
            y: Int,
        ) = done.add("zoom")

        override fun set(
            id: Int,
            value: Float,
        ) = done.add("set $id $value")

        override fun go(place: ScreenPlace) = done.add("go $place")

        override suspend fun settle() {
            slow++
        }

        override suspend fun settleSoon() {
            soon++
        }
    }

    private val phone = Phone()
    private val asked = ArrayList<Pair<String, Boolean>>()
    private var allow = false
    private var clock = 0L
    private var drawn = emptyList<Mark>()
    private val commands = ScreenCommands(true, { phone }, ScreenConsent { ScreenAnswer.Yes }, save = { _, _ -> null }, swift = true)

    private val hands =
        Hands(
            { commands },
            { phone },
            { label, confirmed ->
                asked += label to confirmed
                if (allow) null else JSONObject().put("needs_confirmation", label)
            },
            notesOf = { listOf("send is bottom right") },
            draw = { drawn = it },
            now = { clock },
        )

    private fun run(
        name: String,
        vararg args: Pair<String, Any>,
    ) = runBlocking { hands.run(name, JSONObject().also { for ((k, v) in args) it.put(k, v) }) }.json

    @Test fun everyStepAnswersWithTheScreenAfterItAndWaitsOnlyBriefly() {
        val answer = run("tap", "target" to "Photos")
        assertEquals("done", answer.getString("result"))
        assertTrue(answer.getString("screen"), "[2] button \"Photos\" at 10% 5%" in answer.getString("screen"))
        assertTrue("\"See you at 7\"" in answer.getString("screen"))
        assertEquals("send is bottom right", answer.getString("notes_for_this_app"))
        assertFalse(run("scroll", "direction" to "down").has("notes_for_this_app"))
        assertEquals(listOf("tap 2", "scroll Down"), phone.done)
        assertEquals(0, phone.slow)
        assertEquals(2, phone.soon)
    }

    @Test fun aChainStopsAtTheStepThatNeedsAYes() {
        val answer = run("steps", "steps" to JSONArray(listOf("type \"on my way\"", "tap Send", "back")))
        assertEquals("Send", answer.getString("needs_confirmation"))
        assertEquals(1, answer.getInt("done_before_it"))
        assertEquals(listOf("type on my way"), phone.done)
        assertEquals(listOf("Send" to false), asked)
    }

    @Test fun enterInAMessageAndTheDoCommandAskToo() {
        assertTrue(run("type_text", "text" to "hi", "enter" to true).has("needs_confirmation"))
        assertTrue(run("screen", "command" to "do 'tap Photos' 'tap Send'").has("needs_confirmation"))
        assertTrue(run("screen", "command" to "enter").has("needs_confirmation"))
        assertFalse(phone.done.any { "Send" in it || "Enter" in it || it == "tap 1" })
        allow = true
        assertEquals("done", run("tap", "target" to "1", "confirmed" to true).getString("result"))
        assertEquals("tap 1", phone.done.last())
    }

    @Test fun whatThePhoneAlreadyDidIsntDoneTwice() {
        assertEquals("scroll down", runBlocking { hands.instant(Instant.Scroll("down")) { emptyList() } })
        assertEquals("done", run("scroll", "direction" to "down").getString("result"))
        assertEquals(listOf("scroll Down"), phone.done)
        run("scroll", "direction" to "down")
        assertEquals(2, phone.done.size)

        assertEquals("open Maps", runBlocking { hands.instant(Instant.Open("maps")) { listOf("Maps", "Phone") } })
        run("open_app", "name" to "maps")
        assertEquals(1, phone.done.count { it.startsWith("open") })

        assertEquals("tap photos", runBlocking { hands.instant(Instant.Tap("photos")) { emptyList() } })
        run("tap", "target" to "2")
        assertEquals(1, phone.done.count { it == "tap 2" })
        clock += 10_000
        run("tap", "target" to "2")
        assertEquals(2, phone.done.count { it == "tap 2" })
    }

    @Test fun instantTapsNeverPressSend() {
        assertNull(runBlocking { hands.instant(Instant.Tap("send")) { emptyList() } })
        assertNull(runBlocking { hands.instant(Instant.Open("nothing like it")) { listOf("Maps") } })
        assertTrue(phone.done.isEmpty())
    }

    @Test fun aGameNeedsThePicture() {
        phone.nodes = emptyList()
        val outcome = runBlocking { hands.run("tap", JSONObject().put("target", "50% 85%")) }
        assertTrue(outcome.picture)
        assertEquals(listOf("tap 500 1699"), phone.done)
    }

    @Test fun drawingsFindWhatTheyPointAt() {
        run("draw", "marks" to JSONArray().put(JSONObject().put("shape", "arrow").put("target", "50% 50%").put("to", "Photos").put("label", "here")))
        assertEquals(Mark(Mark.Shape.Arrow, listOf(445, 945, 555, 1055), listOf(0, 0, 200, 200), "here"), drawn.single())
        assertTrue(run("draw", "marks" to JSONArray().put(JSONObject().put("target", "nowhere"))).has("error"))
        run("draw", "marks" to JSONArray())
        assertTrue(drawn.isEmpty())
    }
}
