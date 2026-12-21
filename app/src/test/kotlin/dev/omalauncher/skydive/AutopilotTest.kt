package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutopilotTest {
    private var clock = 0L
    private var labels = listOf("Video", "Like")
    private var picture: Pixels? = null
    private val did = ArrayList<List<String>>()
    private var answer: String? = null

    private fun view() = ScreenView(ScreenApp("a.b", "App"), 1000, 2000, false, labels.mapIndexed { i, l -> ScreenNode("Button", l, "", "", listOf(0, i * 100, 200, i * 100 + 90), click = true) })

    private fun start(vararg args: Pair<String, Any>) =
        runBlocking {
            Autopilot.start(JSONObject().also { for ((k, v) in args) it.put(k, v) }, { view() }, { picture }, { step, _ ->
                did += step
                answer
            }, { clock })
        }

    private fun rules(vararg rules: Pair<String, String?>) = "rules" to JSONArray().also { a -> for ((w, d) in rules) a.put(JSONObject().put("when", w).also { if (d != null) it.put("do", d) }) }

    private fun Autopilot.turns(n: Int): String? {
        repeat(n) {
            clock += 300
            runBlocking { turn() }?.let { return it }
        }
        return null
    }

    @Test fun itTapsWhatItWatchesForEachTimeItShows() {
        val pilot = start(rules("skip ad" to null)).first!!
        assertNull(pilot.turns(10))
        assertTrue(did.isEmpty())
        labels = listOf("Video", "Skip ad", "Like")
        pilot.turns(1)
        assertEquals(listOf(listOf("tap", "1")), did)
        labels = listOf("Video", "Like")
        pilot.turns(10)
        labels = listOf("Skip ad in", "Like")
        pilot.turns(1)
        assertEquals(2, pilot.total)
    }

    @Test fun itEndsWhenItWasAskedTo() {
        val pilot = start(rules("next" to null), "until" to "done", "minutes" to 1).first!!
        labels = listOf("Next")
        assertNull(pilot.turns(5))
        labels = listOf("Done", "Next")
        assertEquals("\"done\" is on the screen", pilot.turns(1))

        labels = listOf("Next")
        assertEquals("it did it 3 times", start(rules("next" to null), "times" to 3).first!!.turns(100))
        assertEquals("the time is up", start(rules("nothing" to null), "minutes" to 0.1).first!!.turns(100))
    }

    @Test fun somethingToAskAboutStopsItAtOnce() {
        labels = listOf("Buy")
        answer = Autopilot.ASKS + "Buy"
        assertEquals(Autopilot.ASKS + "Buy", start(rules("buy" to null)).first!!.turns(1))
        answer = "no"
        assertTrue(start(rules("buy" to null)).first!!.turns(100)!!.startsWith("it didn't work 5 times"))
    }

    @Test fun inAGameItKnowsAButtonByItsLook() {
        labels = emptyList()

        fun game(on: Boolean) =
            Pixels(300, 600, IntArray(180_000) { i ->
                val x = i % 300
                val y = i / 300
                if (on && x in 120..180 && y in 490..530) (if ((x / 6 + y / 6) % 3 == 0) 0xffffff else 0xc02020) else 0x204020
            })
        picture = game(true)
        val pilot = start(rules("50% 85%" to null)).first!!
        picture = game(false)
        assertNull(pilot.turns(5))
        assertTrue(did.isEmpty())
        picture = game(true)
        pilot.turns(1)
        assertEquals("tap", did.single()[0])
        assertEquals(50f, did.single()[1].dropLast(1).toFloat(), 1.5f)
        assertTrue("lists no texts" in start(rules("play" to null)).second)
        assertTrue("nothing to recognize" in start(rules("10% 10%" to null)).second)
    }

    @Test fun whatItCantDoIsSaid() {
        assertNull(start("rules" to JSONArray()).first)
        assertTrue("do is one step" in start(rules("next" to "type hello")).second)
        assertNotNull(start(rules("next" to "scroll down")).first)
    }
}
