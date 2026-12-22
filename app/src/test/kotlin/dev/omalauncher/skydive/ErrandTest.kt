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
    private var yes: Boolean? = false
    private val answers = ArrayDeque<List<String>>()
    private var stopped = 0
    private var glimpse = IntArray(4)
    private var playing = false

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
            picture = { Errand.Shot(ByteArray(1), glimpse) },
            game = { playing },
            inTurn = { it() },
            log =
                object : Errand.Log {
                    override fun decided(
                        ms: Long,
                        by: String,
                    ) = Unit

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
        assertEquals(Errand.How.Declined, go().how)
        assertEquals(listOf("Send"), questions)
        assertTrue(phone.done.isEmpty())

        yes = true
        answers += listOf("tap 0")
        answers += listOf("DONE sent")
        assertEquals(Errand.How.Done, go().how)
        assertEquals(listOf("tap 0"), phone.done)
    }

    @Test fun aNoIsToldApartFromGettingStuck() {
        phone.nodes = listOf(button("Send"))
        yes = false
        answers += listOf("tap Send")
        assertEquals(Errand.How.Declined, go().how)
    }

    @Test fun noAnswerIsNotANo() {
        phone.nodes = listOf(button("Send"))
        yes = null
        answers += listOf("tap Send")
        val end = go()
        assertEquals(Errand.How.Asks, end.how)
        assertEquals("Send", end.waitsFor)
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
        assertEquals(FastModel.Level.Quick, asked[0].level)
        assertEquals(FastModel.Level.Sharp, asked[1].level)
        assertTrue("didn't work" in asked[1].text)
        assertEquals(4, asked.size)
    }

    @Test fun theSameStepOnTheSameScreenOverAndOverEnds() {
        phone.nodes = listOf(button("Like"))
        repeat(12) { answers += listOf("tap Like") }
        assertEquals(Errand.How.Stuck, go().how)
        assertEquals(5, asked.size)
        assertEquals(FastModel.Level.Sharp, asked[2].level)
    }

    @Test fun aBrokenConnectionIsTriedOnceMore() {
        repeat(3) { answers += listOf("!") }
        assertEquals(Errand.How.Stuck, go().how)
        assertEquals(2, asked.size)
    }

    @Test fun placesInAPictureAreThousandthsOfTheScreenWhateverItsSize() {
        phone.nodes = emptyList()
        answers += listOf("tap 512 870", "tap 100 50")
        answers += listOf("DONE")
        go()
        assertEquals(listOf("tap 511 1739", "tap 100 100"), phone.done)
        assertEquals(FastModel.Level.Sharp, asked[0].level)
        assertTrue(asked[0].picture != null)
        assertTrue("1. tap 512 870" in asked[1].text)
    }

    @Test fun aScreenWithOneNamelessSurfaceIsAPictureToo() {
        phone.nodes = listOf(ScreenNode("View", "", "", "", listOf(0, 0, 1000, 2000), click = true))
        answers += listOf("DONE")
        go()
        assertTrue(asked[0].picture != null)
        assertTrue("nothing useful is listed" in asked[0].text)
    }

    @Test fun buttonsWithoutNamesBringThePictureAlongWithTheList() {
        phone.nodes = List(6) { ScreenNode("ImageView", "", "", "", listOf(0, it * 100, 90, it * 100 + 90), click = true) } + button("Close")
        answers += listOf("DONE")
        go()
        assertTrue(asked[0].picture != null)
        assertEquals(FastModel.Level.Quick, asked[0].level)
        assertTrue("Close" in asked[0].text)
    }

    @Test fun aTapThatChangedNothingIsSaidSo() {
        phone.nodes = emptyList()
        answers += listOf("tap 500 500")
        answers += listOf("tap 400 400")
        answers += listOf("DONE")
        phone.after = { if (done.size == 2) glimpse = IntArray(4) { 200 } }
        go()
        assertTrue("nothing on the screen changed" in asked[1].text)
        assertEquals(1, Regex("nothing on the screen changed").findAll(asked[2].text).count())
    }

    @Test fun tappingTheSameDeadPlaceEnds() {
        phone.nodes = emptyList()
        repeat(12) { answers += listOf("tap 500 500") }
        assertEquals(Errand.How.Stuck, go().how)
        assertTrue(asked.size <= 6)
    }

    @Test fun aGameGoesOnForManyMoves() {
        phone.nodes = emptyList()
        playing = true
        phone.after = { glimpse = IntArray(4) { done.size * 20 % 250 } }
        repeat(80) { answers += listOf("tap ${100 + it} 500") }
        answers += listOf("DONE won")
        assertEquals(Errand.How.Done, go("win").how)
        assertEquals(80, phone.done.size)
        assertTrue("This is a game" in asked[0].instruction)
    }

    @Test fun linesAreRead() {
        fun step(vararg words: String) = Line.Step(words.toList())
        assertEquals(step("open", "Google Maps"), Errand.read("open Google Maps"))
        assertEquals(step("open", "https://www.youtube.com/results?search_query=lofi%20beats"), Errand.read("- open https://www.youtube.com/results?search_query=lofi%20beats"))
        assertEquals(step("tap", "12"), Errand.read("tap [12]"))
        assertEquals(step("tap", "text", "7"), Errand.read("tap \"7\""))
        assertEquals(step("tap", "50%", "85%"), Errand.read("tap 50% 85%"))
        assertEquals(step("tap", "51.2%", "87.0%"), Errand.read("tap 512 870"))
        assertEquals(step("tap", "51.2%", "87.0%"), Errand.read("tap 512, 870"))
        assertEquals(step("swipe", "50.0%", "80.0%", "50.0%", "20.0%"), Errand.read("swipe 500 800 500 200"))
        assertNull(Errand.read("tap 540 1900"))
        assertEquals("tap 512 870", Errand.shown(listOf("tap", "51.2%", "87.0%")))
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
