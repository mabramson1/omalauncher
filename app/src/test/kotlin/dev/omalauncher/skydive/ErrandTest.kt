package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.settingsPage
import dev.omalauncher.skydive.Errand.Line
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ErrandTest {
    private val phone = HandsTest.Phone()
    private var clock = 0L
    private val commands = ScreenCommands(true, { phone }, ScreenConsent { ScreenAnswer.Yes }, save = { _, _ -> null }, swift = true, sleep = {})
    private val hands = Hands({ commands }, { phone }, { _, _ -> error("it asks by itself") }, now = { clock }, sleep = { clock += it })
    private val asked = ArrayList<FastModel.Request>()
    private val questions = ArrayList<String>()
    private var yes = false
    private val answers = ArrayDeque<List<String>>()
    private var stopped = 0

    private val errand =
        Errand(
            hands,
            think = { request ->
                asked += request
                val lines = ArrayDeque(answers.removeFirstOrNull() ?: listOf("STUCK nothing more"))
                object : FastModel.Lines {
                    override suspend fun next() = lines.removeFirstOrNull()?.also { if (it == "!") throw IOException("no network") }

                    override fun stop() {
                        stopped++
                    }
                }
            },
            allowed = { questions += it; yes },
            picture = { ByteArray(1) },
            inTurn = { it() },
            log =
                object : Errand.Log {
                    override fun decided(ms: Long) = Unit

                    override fun did(step: String) = Unit

                    override fun note(text: String) = Unit
                },
            now = { clock },
        )

    private fun button(name: String) = ScreenNode("Button", name, "", "", listOf(0, 0, 200, 200), click = true)

    private fun go(
        goal: String = "do it",
        maybe: Boolean = false,
    ) = runBlocking { errand.run(goal, "", maybe) }

    @Test fun severalStepsGoWithOneAnswerAndItLooksBeforeSayingDone() {
        phone.nodes = listOf(button("Search"))
        phone.after = { done -> if (done == "open") nodes = listOf(button("Home"), button("Search")) else if (done == "tap 1") nodes = listOf(ScreenNode("EditText", "", "Search", "", listOf(0, 0, 900, 100), edit = true, focused = true)) }
        answers += listOf("open YouTube", "tap Search", "type \"lofi\"", "enter", "DONE playing it")
        answers += listOf("DONE it shows lofi videos")
        val end = go()
        assertEquals(Errand.How.Done, end.how)
        assertEquals("it shows lofi videos", end.said)
        assertEquals(listOf("open YouTube", "tap 1", "type lofi", "key Enter"), phone.done)
        assertEquals(2, asked.size)
        assertTrue("1. open YouTube" in asked[1].text)
        assertEquals(2, stopped)
    }

    @Test fun nothingIsSentWithoutAYes() {
        phone.nodes = listOf(button("Send"), button("Photos"))
        answers += listOf("tap Send")
        assertEquals(Errand.How.Stuck, go().how)
        assertEquals(listOf("Send"), questions)
        assertTrue(phone.done.isEmpty())

        yes = true
        answers += listOf("tap 0")
        answers += listOf("DONE sent")
        assertEquals(Errand.How.Done, go().how)
        assertEquals(listOf("tap 0"), phone.done)
    }

    @Test fun aNumberFromBeforeIsntTappedOnAnotherScreen() {
        phone.nodes = listOf(button("Next"), button("Skip"))
        phone.after = { nodes = listOf(button("Delete"), button("Pay")) }
        answers += listOf("tap 0", "tap 1")
        answers += listOf("DONE")
        go()
        assertEquals(listOf("tap 0"), phone.done)
        assertTrue(questions.isEmpty())
    }

    @Test fun wordsThatArentForThePhoneAreLeftAlone() {
        for (answer in listOf("NO", "DONE it's sunny", "ASK which one?")) {
            answers += listOf(answer)
            assertEquals(answer, Errand.How.NotForThePhone, go("how are you", maybe = true).how)
        }
        answers += listOf("!")
        assertEquals(Errand.How.NotForThePhone, go("how are you", maybe = true).how)
        assertFalse(errand.decided)
        assertTrue(phone.done.isEmpty())
    }

    @Test fun whenNothingWorksASmarterModelTriesAndThenItGivesUp() {
        phone.nodes = listOf(button("Photos"))
        repeat(6) { answers += listOf("tap Nowhere") }
        val end = go()
        assertEquals(Errand.How.Stuck, end.how)
        assertFalse(asked[0].careful)
        assertTrue(asked[1].careful)
        assertTrue("didn't work" in asked[1].text)
        assertEquals(4, asked.size)
    }

    @Test fun theSameStepOnTheSameScreenOverAndOverEnds() {
        phone.nodes = listOf(button("Like"))
        repeat(12) { answers += listOf("tap Like") }
        assertEquals(Errand.How.Stuck, go().how)
        assertEquals(5, asked.size)
        assertTrue(asked[2].careful)
    }

    @Test fun aBrokenConnectionIsTriedOnceMore() {
        repeat(3) { answers += listOf("!") }
        assertEquals(Errand.How.Stuck, go().how)
        assertEquals(2, asked.size)
    }

    @Test fun linesAreRead() {
        fun step(vararg words: String) = Line.Step(words.toList())
        assertEquals(step("open", "Google Maps"), Errand.read("open Google Maps"))
        assertEquals(step("open", "https://www.youtube.com/results?search_query=lofi%20beats"), Errand.read("- open https://www.youtube.com/results?search_query=lofi%20beats"))
        assertEquals(step("tap", "12"), Errand.read("tap [12]"))
        assertEquals(step("tap", "text", "7"), Errand.read("tap \"7\""))
        assertEquals(step("tap", "50%", "85%"), Errand.read("tap 50% 85%"))
        assertEquals(step("tap", "text", "Don't allow"), Errand.read("tap Don't allow"))
        assertEquals(step("type", "I'm on my way"), Errand.read("type \"I'm on my way\""))
        assertEquals(step("fill", "4", "new york"), Errand.read("2. fill 4 \"new york\""))
        assertEquals(step("key", "enter"), Errand.read("enter"))
        assertEquals(step("scroll", "to", "Privacy"), Errand.read("scroll to \"Privacy\""))
        assertEquals(step("set", "3", "70"), Errand.read("set 3 70"))
        assertEquals(Line.Done("dark mode is on"), Errand.read("DONE dark mode is on"))
        assertEquals(Line.NotForThePhone, Errand.read("NO"))
        assertNull(Errand.read("```"))
        assertNull(Errand.read("I will now open the app"))
    }

    @Test fun settingsPagesOpenByName() {
        assertEquals("android.settings.BLUETOOTH_SETTINGS", settingsPage("settings:bluetooth"))
        assertEquals("android.settings.WIFI_SETTINGS", settingsPage("settings:Wi-Fi"))
        assertEquals("android.settings.SETTINGS", settingsPage("settings:something else"))
        assertNull(settingsPage("Settings"))
    }
}
