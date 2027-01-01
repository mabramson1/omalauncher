package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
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
    private var look: Pixels? = null
    private var peeks: () -> Pixels? = { look }

    private var onHidden = false
    private var onItsOwn = false
    private val lookedFor = ArrayList<String>()
    private val searchedFor = ArrayList<String>()
    private var web: (String) -> String? = { "The Knicks, 110 to 98." }
    private var answering = 0L

    private val errand by lazy {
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
            allowed = { questions += it; clock += answering; yes },
            picture = { numbers -> Errand.Shot(ByteArray(1), glimpse, look, numbered = numbers != null) },
            game = { playing },
            peek = { peeks() },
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
            hidden = onHidden,
            alone = onItsOwn,
            lookUp = { words -> lookedFor += words; "calendar, Sun Jan 3 11:00: Check-out Hyatt" },
            search = { question -> searchedFor += question; web(question) },
        )
    }

    private fun button(name: String) = ScreenNode("Button", name, "", "", listOf(0, 0, 200, 200), click = true)

    private fun go(
        goal: String = "do it",
        maybe: Boolean = false,
    ) = runBlocking { errand.run(goal, "", maybe) }

    private fun words(said: String) = ScreenNode("TextView", said, "", "", listOf(0, 400, 900, 500))

    @Test fun whatItExpectedToSeeSavesTheLastLook() {
        phone.nodes = listOf(button("Save"))
        phone.after = { nodes = listOf(button("Alarms"), words("Alarm set for 7:00")) }
        answers += listOf("tap Save", "EXPECT \"alarm set\" Your alarm is set.")
        val end = go()
        assertEquals(Errand.How.Done, end.how)
        assertEquals("Your alarm is set.", end.said)
        assertEquals(1, asked.size)
    }

    @Test fun whatDoesntShowUpIsLookedAtAgain() {
        phone.nodes = listOf(button("Save"))
        answers += listOf("tap Save", "EXPECT \"Alarm set\" Your alarm is set.")
        answers += listOf("DONE it wants a time first")
        assertEquals("it wants a time first", go().said)
        assertEquals(2, asked.size)
    }

    @Test fun whatWasThereAlreadyOrOnlyInAFieldProvesNothing() {
        phone.nodes = listOf(button("Save"), words("Alarm set"))
        answers += listOf("tap Save", "EXPECT \"Alarm set\" Done.")
        answers += listOf("DONE looked")
        assertEquals("looked", go().said)

        phone.nodes = listOf(button("Next"))
        phone.after = { nodes = listOf(ScreenNode("EditText", "Running late", "", "", listOf(0, 0, 900, 100), edit = true)) }
        answers += listOf("tap Next", "EXPECT \"Running late\" Sent.")
        answers += listOf("DONE looked again")
        assertEquals("looked again", go().said)
    }

    @Test fun anExpectationAloneIsNoAnswer() {
        phone.nodes = listOf(button("Save"))
        answers += listOf("EXPECT \"Chat\" Done.")
        answers += listOf("DONE looked")
        assertEquals("looked", go().said)
    }

    private val sight = SightTest()

    private fun shows(
        x: Float,
        y: Float = 0.85f,
        word: String = "PLAY",
    ) = sight.screen(listOf(Triple(word, x, y)))

    @Test fun aTapFollowsWhatMovedWhileItWasThinking() {
        phone.nodes = emptyList()
        look = shows(0.5f)
        peeks = { shows(0.53f) }
        answers += listOf("tap 500 850")
        answers += listOf("DONE")
        go()
        val (x, y) = phone.done.single().removePrefix("tap ").split(' ').map(String::toInt)
        assertTrue("$x", x in 520..540)
        assertTrue("$y", y in 1680..1720)
    }

    @Test fun aTapOnAPictureThatIsGoneIsSkippedAndItLooksAgain() {
        phone.nodes = emptyList()
        look = shows(0.5f)
        peeks = { shows(0.5f, 0.2f, "SHOP") }
        answers += listOf("tap 500 850", "tap 100 100")
        answers += listOf("tap 500 200")
        answers += listOf("DONE")
        go()
        assertEquals(listOf("tap 500 400"), phone.done)
        assertEquals(3, asked.size)
        assertFalse("nothing on the screen changed" in asked[1].text)
    }

    @Test fun aScreenThatOnlyShimmersIsTappedTheSecondTime() {
        phone.nodes = emptyList()
        look = shows(0.5f)
        peeks = { shows(0.5f, 0.2f, "SHOP") }
        repeat(3) { answers += listOf("tap 500 850") }
        answers += listOf("DONE")
        phone.after = { glimpse = IntArray(4) { done.size * 60 } }
        go()
        assertEquals(2, phone.done.size)
        assertEquals(4, asked.size)
    }

    private fun planned(goal: String = "do it") = runBlocking { errand.foresee(goal, "") }

    @Test fun aPlanMadeWhileTheUserTalkedIsUsedWithoutAskingAgain() {
        phone.nodes = listOf(button("Photos"))
        phone.after = { nodes = listOf(words("Your photos")) }
        answers += listOf("tap Photos", "EXPECT \"Your photos\" Here they are.")
        val plan = planned()
        assertTrue(phone.done.isEmpty())
        val end = runBlocking { errand.run("do it", "", maybe = true) { plan } }
        assertEquals("Here they are.", end.said)
        assertEquals(1, asked.size)
    }

    @Test fun aPlanForAnotherScreenIsThrownAway() {
        phone.nodes = listOf(button("Photos"))
        answers += listOf("tap Photos")
        val plan = planned()
        phone.nodes = listOf(button("Delete"))
        clock += 5_000
        answers += listOf("DONE looked")
        assertEquals("looked", runBlocking { errand.run("do it", "") { plan } }.said)
        assertTrue(phone.done.isEmpty())
        assertEquals(2, asked.size)
        assertEquals(2, stopped)
    }

    @Test fun aPlanThatNeverArrivedIsMadeAgain() {
        phone.nodes = listOf(button("Photos"))
        answers += listOf("!")
        val plan = planned()
        answers += listOf("tap Photos")
        answers += listOf("DONE there")
        assertEquals("there", runBlocking { errand.run("do it", "", maybe = true) { plan } }.said)
        assertEquals(listOf("tap 0"), phone.done)
    }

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

    @Test fun behindTheUsersBackEveryStepIsThoughtThrough() {
        onHidden = true
        phone.nodes = listOf(button("Photos"))
        answers += listOf("tap Photos")
        answers += listOf("DONE")
        go()
        assertTrue(asked.isNotEmpty())
        assertTrue(asked.all { it.level == FastModel.Level.Sharp })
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
        assertTrue("numbers are the ones in brackets" in asked[0].text)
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
        assertEquals(step("drag", "10.0%", "50.0%", "90.0%", "50.0%"), Errand.read("drag 100 500 900 500"))
        assertEquals(step("drag", "10.0%", "50.0%", "90.0%", "50.0%", "hold"), Errand.read("drag 100 500 900 500 hold"))
        assertEquals("drag 100 500 900 500 hold", Errand.shown(listOf("drag", "10.0%", "50.0%", "90.0%", "50.0%", "hold")))
        assertNull(Errand.read("drag 100 500 900 500 slowly"))
        assertNull(Errand.read("drag 100 500"))
        assertEquals(Line.Expect("Alarm set", "Your alarm is set."), Errand.read("EXPECT \"Alarm set\" Your alarm is set."))
        assertEquals(Line.Expect("Sent", ""), Errand.read("EXPECT “Sent”"))
        assertNull(Errand.read("EXPECT something good"))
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

    @Test fun aButtonOnlyThePictureShowsIsAskedAboutByItsWords() {
        phone.nodes = emptyList()
        yes = false
        answers += listOf("tap 500 900 \"Place order\"")
        assertEquals(Errand.How.Declined, go().how)
        assertEquals(listOf("Place order"), questions)
        assertTrue(phone.done.isEmpty())
    }

    @Test fun onTheHiddenScreenItSaysWhatItTapsInAPicture() {
        onHidden = true
        phone.nodes = emptyList()
        answers += listOf("tap 500 900")
        answers += listOf("tap 500 900 \"Search\"")
        answers += listOf("DONE found it")
        assertEquals("found it", go().said)
        assertEquals(1, phone.done.size)
        assertTrue("write the words" in asked[1].text)
        assertTrue("tap 500 900 \"Search\"" in asked[2].text)
        assertTrue("second screen" in asked[0].instruction)
    }

    @Test fun aSlowCheckoutIsWaitedForInsteadOfPaidTwice() {
        yes = true
        phone.nodes = listOf(button("Place order"), words("Total $4.50"))
        answers += listOf("tap Place order")
        answers += listOf("DONE ordered")
        phone.onRead = { if (questions.isNotEmpty() && clock > 5_000) nodes = listOf(button("Track"), words("Order placed")) }
        assertEquals("ordered", go().said)
        assertEquals(1, phone.done.size)
        assertTrue("Order placed" in asked[1].text)
        assertTrue("second time" !in asked[1].text)
    }

    @Test fun aPaymentThatShowsNothingIsntPressedAgain() {
        yes = true
        phone.nodes = listOf(button("Place order"), words("Total $4.50"))
        answers += listOf("tap Place order")
        answers += listOf("STUCK it isn't clear whether it went through")
        answers += listOf("STUCK it isn't clear whether it went through")
        assertEquals(Errand.How.Stuck, go().how)
        assertEquals(1, phone.done.size)
        assertTrue("Never press it a second time" in asked[1].text)
    }

    @Test fun whatItDidReadsLikeWords() {
        assertEquals("tap Place order", plainly("tap 500 900 \"Place order\""))
        assertEquals("tap 500 900", plainly("tap 500 900"))
        assertEquals("open X", plainly("open X"))
    }

    @Test fun aGameNeedsNoWordsAndIsntAskedAbout() {
        onHidden = true
        playing = true
        phone.nodes = emptyList()
        answers += listOf("tap 500 900", "tap 300 900 \"Buy\"")
        answers += listOf("DONE won")
        assertEquals(Errand.How.Done, go("win").how)
        assertEquals(2, phone.done.size)
        assertTrue(questions.isEmpty())
    }

    @Test fun waitingForTheUserTakesNoTimeFromTheTask() {
        onHidden = true
        yes = true
        answering = 60 * 60_000L
        phone.nodes = listOf(button("Send"), button("Next"))
        answers += listOf("tap Send")
        answers += listOf("DONE sent")
        assertEquals("sent", go().said)
    }

    private fun word(
        said: String,
        x: Int,
        y: Int,
    ) = ScreenNode("Word", said, "", "", listOf(x, y, x + 100, y + 40), click = true, pictured = true)

    @Test fun theWordsOnAPictureComeWithIt() {
        phone.nodes = emptyList()
        phone.words = listOf(word("Play Hand", 200, 1700), word("Discard", 700, 1700))
        answers += listOf("tap 900")
        answers += listOf("tap \"Play Hand\"")
        answers += listOf("DONE")
        go()
        assertTrue(asked[0].text, "[900] \"Play Hand\" at 25% 86%" in asked[0].text)
        assertEquals(listOf("tap 250 1719", "tap 250 1719"), phone.done)
    }

    @Test fun aWordOnAPictureThatPaysIsAskedAboutExceptInAGame() {
        phone.nodes = emptyList()
        phone.words = listOf(word("Buy", 200, 1700))
        answers += listOf("tap 900")
        assertEquals(Errand.How.Declined, go().how)
        assertEquals(listOf("Buy"), questions)

        playing = true
        answers += listOf("tap 900")
        answers += listOf("DONE")
        assertEquals(Errand.How.Done, go().how)
        assertEquals(1, questions.size)
        assertEquals(listOf("tap 250 1719"), phone.done)
    }

    @Test fun aPageThatIsntListedComesWithAPicture() {
        phone.nodes = listOf(button("Home"), button("Tabs"), button("More"), button("Reload"))
        answers += listOf("DONE looked")
        go()
        assertNull(asked[0].picture)
        phone.unread = true
        answers += listOf("DONE looked")
        go()
        assertTrue(asked[1].picture != null)
        assertTrue("web page on it isn't listed" in asked[1].text)
    }

    @Test fun thePlaceMayComeWithItsWords() {
        assertEquals(Line.Step(listOf("tap", "51.2%", "87.0%"), "Place order"), Errand.read("tap 512 870 \"Place order\""))
        assertEquals(Line.Step(listOf("hold", "51.2%", "87.0%"), "A photo"), Errand.read("hold 512, 870 “A photo”"))
        assertEquals(Line.Step(listOf("tap", "51.2%", "87.0%")), Errand.read("tap 512 870 \"\""))
    }

    @Test fun aQuestionIsLookedUpAndAnswered() {
        onItsOwn = true
        answers += listOf("LOOK checkout hotel")
        answers += listOf("DONE You check out Sunday at 11.")
        val end = go("when is my check out", maybe = true)
        assertEquals(Errand.How.Done, end.how)
        assertEquals("You check out Sunday at 11.", end.said)
        assertEquals(listOf("checkout hotel"), lookedFor)
        assertTrue(asked[1].text, "Check-out Hyatt" in asked[1].text)
    }

    @Test fun lookingForeverEndsInAnAnswerToo() {
        onItsOwn = true
        repeat(20) { answers += listOf("LOOK hotel") }
        assertEquals(Errand.How.Stuck, go("when is my check out").how)
        assertTrue("${lookedFor.size}", lookedFor.size <= 6)
    }

    @Test fun whatGoesOnIsHandedBackOnceTheWayThereIsDone() {
        phone.nodes = listOf(button("X"))
        answers += listOf("tap X", "KEEP 5 scroll down")
        val end = go("doomscroll for me")
        assertEquals(Errand.How.Keeps, end.how)
        assertEquals(Ongoing(listOf(listOf("scroll", "down")), 5_000), end.keeps)
        assertEquals(listOf("tap X"), errand.did.toList())
    }

    @Test fun aNumberThatGoesOnIsItsName() {
        phone.nodes = listOf(button("Next"))
        answers += listOf("KEEP 3 tap 0 UNTIL \"The end\"")
        assertEquals(Ongoing(listOf(listOf("tap", "text", "Next")), 3_000, "The end"), go().keeps)
    }

    @Test fun whatTheAgentIsForIsPassedOn() {
        onItsOwn = true
        answers += listOf("OMA")
        assertEquals(Errand.How.ForOma, go("write up my notes from today", maybe = true).how)
    }

    @Test fun outOfSightItWatchesToo() {
        onHidden = true
        phone.nodes = listOf(words("Arriving in 5 min"))
        answers += listOf("KEEP 30 wait UNTIL CHANGED")
        val end = go("tell me when my Uber is 2 minutes away")
        assertEquals(Errand.How.Keeps, end.how)
        assertEquals(Ongoing(listOf(listOf("wait")), 30_000, changes = true), end.keeps)
    }

    @Test fun theWebAnswersWithoutLeavingTheScreen() {
        onItsOwn = true
        phone.nodes = listOf(button("Save"))
        answers += listOf("WEB who won the Knicks game last night")
        val end = go("who won last night")
        assertEquals(Errand.How.Done, end.how)
        assertEquals("The Knicks, 110 to 98.", end.said)
        assertEquals(listOf("who won the Knicks game last night"), searchedFor)
        assertEquals("nothing else is asked", 1, asked.size)
    }

    @Test fun whatTheWebSaysCanBeGoneOnWith() {
        onItsOwn = true
        phone.nodes = listOf(button("Save"))
        answers += listOf("FIND who won the Knicks game last night")
        answers += listOf("DONE texted")
        assertEquals("texted", go("text Dana who won").said)
        assertTrue("The Knicks, 110 to 98." in asked[1].text)
    }

    @Test fun aWebThatDoesntAnswerLeavesTheScreenToLookItUp() {
        onItsOwn = true
        web = { null }
        phone.nodes = listOf(button("Save"))
        answers += listOf("WEB who won")
        answers += listOf("DONE the Knicks")
        assertEquals("the Knicks", go("who won").said)
        assertTrue("open a search link" in asked[1].text)
    }
}
