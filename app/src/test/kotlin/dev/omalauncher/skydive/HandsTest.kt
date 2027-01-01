package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenKey
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenRange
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HandsTest {
    internal class Phone : ScreenControl {
        val done = ArrayList<String>()
        var slow = 0
        var picture: Pixels? = null
        var after: Phone.(String) -> Unit = {}
        var soon = 0
        var scrolled: () -> Unit = {}
        var scrolls = true
        var swiped: () -> Unit = {}
        var nodes =
            listOf(
                ScreenNode("EditText", "", "Message", "compose", listOf(0, 1800, 800, 2000), edit = true, focused = true),
                ScreenNode("Button", "Send", "", "send", listOf(800, 1800, 1000, 2000), click = true),
                ScreenNode("Button", "Photos", "", "", listOf(0, 0, 200, 200), click = true),
                ScreenNode("TextView", "See you at 7", "", "", listOf(0, 400, 900, 500)),
            )
        var app = ScreenApp("a.chat", "Chat")

        override fun locked() = false

        override suspend fun aside() = Unit

        var onRead: Phone.() -> Unit = {}
        var ids: List<Int>? = null
        var unread = false

        override suspend fun read(): ScreenView {
            onRead()
            return ScreenView(app, 1000, 2000, keyboard = false, nodes = nodes, ids = ids ?: nodes.indices.toList(), unread = unread)
        }

        var words = emptyList<ScreenNode>()

        override suspend fun written(
            view: ScreenView,
            on: Pixels?,
        ) = if (view.pictureOnly && words.isNotEmpty()) view.with(words, words.indices.map { it + 900 }) else view

        override fun hidden(): String? = null

        override fun size() = 1000 to 2000

        override fun front() = app

        override suspend fun shot() = null

        override fun nodeApp(id: Int) = app.takeIf { id in nodes.indices || id - 900 in words.indices }

        override fun appAt(
            x: Int,
            y: Int,
        ) = app

        override suspend fun inputApp() = app

        override suspend fun tap(id: Int) = done.add("tap $id").also { after("tap $id") }

        override suspend fun tap(
            x: Int,
            y: Int,
        ) = done.add("tap $x $y").also { after("tap") }

        override suspend fun look(
            edge: Int,
            again: Boolean,
        ) = picture

        override suspend fun hold(id: Int) = done.add("hold $id")

        override suspend fun hold(
            x: Int,
            y: Int,
        ) = done.add("hold $x $y")

        override suspend fun open(target: String): String? = null.also {
                done += "open $target"
                after("open")
            }

        override fun scrollApp(id: Int?) = app

        override suspend fun scroll(
            id: Int?,
            way: ScrollWay,
        ) = scrolls && done.add("scroll $way").also { scrolled() }

        override fun reveal(text: String) = ScreenReveal.NotListed

        override fun field(id: Int) = nodes[id].edit

        override fun focused(id: Int) = nodes[id].focused

        override suspend fun swipe(
            from: Pair<Int, Int>,
            to: Pair<Int, Int>,
            ms: Long,
        ) = done.add("swipe").also { swiped() }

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
    private val naps = ArrayList<Long>()
    private val commands = ScreenCommands(true, { phone }, ScreenConsent { ScreenAnswer.Yes }, save = { _, _ -> null }, swift = true, sleep = { naps += it })
    private val learned = ArrayList<Route>()
    private val habits by lazy { Habits(Routes(File(folder.root, "r.json")), { clock }) { learned += it } }

    @get:Rule val folder = TemporaryFolder()

    private val hands by lazy {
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
            habits = habits,
            sleep = { clock += it },
        )
    }

    private fun run(
        name: String,
        vararg args: Pair<String, Any>,
    ) = runBlocking { hands.run(name, JSONObject().also { for ((k, v) in args) it.put(k, v) }) }.json

    @Test fun aTapThatLandsJustBesideAButtonIsMovedOntoIt() {
        val phone = Phone()
        val hands = handsOn(phone)
        phone.nodes = listOf(button("Play", 400, 1000), button("Stop", 800, 1000), ScreenNode("TextView", "A song", "", "", listOf(0, 0, 900, 100)))

        fun tap(
            x: String,
            y: String,
        ) = phone.done.clear().let { runBlocking { hands.step(listOf("tap", x, y), phone.read(), later = false) } }.let { phone.done.single() }
        assertEquals("tap 450 1049", tap("38%", "52%"))
        assertEquals("a gap that belongs to no one", "tap 200 1039", tap("20%", "52%"))
        assertEquals("words of their own", "tap 889 40", tap("89%", "2%"))
        phone.nodes = listOf(button("Left", 400, 1000), button("Right", 530, 1000))
        assertEquals("as near to the one as to the other", "tap 514 1039", tap("51.5%", "52%"))
    }

    @Test fun aNearMissOnSendStillAsks() {
        val phone = Phone()
        val hands = handsOn(phone)
        phone.nodes = listOf(button("Send", 400, 1000), ScreenNode("EditText", "Running late", "", "", listOf(0, 1800, 800, 1900), edit = true, label = "Message"), ScreenNode("TextView", "Dana", "", "", listOf(100, 60, 400, 120)))
        val why = runBlocking { hands.step(listOf("tap", "38%", "52%"), phone.read(), later = false) }
        assertEquals(Spot.ASKS + "Send", why)
        assertEquals("Running late", hands.concern("Send")?.text)
        assertEquals("Dana", hands.concern("Send")?.to)
        assertTrue(phone.done.isEmpty())
    }

    @Test fun aSliderThatPaysAsksToo() {
        val phone = Phone()
        phone.nodes = listOf(ScreenNode("SeekBar", "Slide to pay", "", "", listOf(100, 1500, 900, 1600)))
        val why = runBlocking { handsOn(phone).step(listOf("drag", "15%", "77%", "85%", "77%"), phone.read(), later = false) }
        assertEquals(Spot.ASKS + "Slide to pay", why)
        phone.nodes = listOf(ScreenNode("SeekBar", "Brightness", "", "", listOf(100, 1500, 900, 1600)))
        assertNull(runBlocking { handsOn(phone).step(listOf("drag", "15%", "77%", "85%", "77%"), phone.read(), later = false) })
        assertEquals(listOf("swipe"), phone.done)
    }

    private fun button(
        name: String,
        x: Int,
        y: Int,
    ) = ScreenNode("Button", name, "", "", listOf(x, y, x + 100, y + 100), click = true)

    private fun handsOn(phone: Phone): Hands {
        val commands = ScreenCommands(true, { phone }, ScreenConsent { ScreenAnswer.Yes }, save = { _, _ -> null }, swift = true, sleep = {})
        return Hands({ commands }, { phone }, { _, _ -> null }, sleep = {})
    }

    private fun word(
        said: String,
        x: Int,
        y: Int,
    ) = ScreenNode("Word", said, "", "", listOf(x, y, x + 100, y + 40), click = true, pictured = true)

    @Test fun aWordOnAPictureIsTappedByItsName() {
        phone.nodes = emptyList()
        phone.words = listOf(word("Play Hand", 200, 1500), word("Shop", 700, 1500))
        assertEquals("tap play hand", at(Instant.Tap("play hand")))
        run("tap", "target" to "Shop")
        assertEquals(listOf("tap 900", "tap 901"), phone.done)
    }

    @Test fun theUsersOwnTapIsDoneAndNotedByName() {
        phone.nodes = listOf(button("Photos", 0, 0), ScreenNode("EditText", "old words", "", "", listOf(0, 1800, 800, 1900), edit = true, label = "Message"), ScreenNode("ImageView", "", "", "", listOf(400, 1000, 500, 1100), click = true))
        phone.picture = Pixels(100, 200, IntArray(20_000) { i -> if ((i % 100) / 3 % 2 == (i / 100) / 3 % 2) 0xffffff else 0x204020 })

        fun follow(
            word: String,
            x: Float,
            y: Float,
        ) = runBlocking { hands.follow(word, x, y) }
        assertEquals(RouteStep(listOf("tap", "text", "Photos")), follow("tap", 0.05f, 0.02f))
        assertEquals("a field by its name, not by what's in it", RouteStep(listOf("tap", "text", "Message")), follow("tap", 0.2f, 0.92f))
        assertEquals(RouteStep(listOf("hold", "text", "Photos")), follow("hold", 0.05f, 0.02f))
        val nameless = follow("tap", 0.45f, 0.52f)!!
        assertEquals(listOf("tap", "45.0%", "52.5%"), nameless.words)
        assertTrue(nameless.sight != null)
        assertEquals(listOf("tap 0", "tap 200 1840", "hold 0", "tap 450 1040"), phone.done)
    }

    @Test fun theUsersOwnSwipeScrollsOrSlides() {
        val list = ScreenNode("RecyclerView", "", "", "", listOf(0, 0, 1000, 1500), scroll = true)
        val slider = ScreenNode("SeekBar", "Volume", "", "", listOf(100, 1600, 900, 1700), range = ScreenRange(0f, 10f, 5f))
        phone.nodes = listOf(list, slider, button("Photos", 0, 0))

        fun follow(
            from: Pair<Float, Float>,
            to: Pair<Float, Float>,
        ) = runBlocking { hands.followed(from, to, 200) }!!.words
        assertEquals(listOf("scroll", "down"), follow(0.5f to 0.6f, 0.52f to 0.2f))
        assertEquals(listOf("scroll", "right"), follow(0.8f to 0.4f, 0.2f to 0.42f))
        assertEquals(listOf("swipe", "20.0%", "82.0%", "80.0%", "82.0%"), follow(0.2f to 0.82f, 0.8f to 0.82f))
        assertEquals(listOf("swipe", "swipe", "swipe"), phone.done)
    }

    @Test fun whatShowsUpInAPictureIsSeen() {
        phone.nodes = emptyList()
        assertFalse(runBlocking { hands.comes("You win", null) })
        phone.words = listOf(word("You win!", 200, 300))
        assertTrue(runBlocking { hands.comes("You win", null) })
    }

    @Test fun aLearnedTapOnAWordFindsItAgain() {
        phone.nodes = emptyList()
        phone.words = listOf(word("Play Hand", 200, 1500))
        assertNull(runBlocking { hands.replay(listOf(RouteStep(listOf("tap", "text", "Play Hand")))) }.stopped)
        assertEquals(listOf("tap 900"), phone.done)
    }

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

    private fun at(command: Instant) = runBlocking { hands.instant(command) { listOf("Maps", "Phone") } }

    @Test fun typingGoesIntoTheFieldAndNeverSends() {
        assertEquals("type on my way", at(Instant.Type("on my way")))
        assertNull("enter would send it", at(Instant.Enter))
        assertEquals(listOf("type on my way"), phone.done)
    }

    @Test fun searchingOpensTheBoxTypesAndGoes() {
        phone.nodes = listOf(ScreenNode("Button", "", "Search", "", listOf(0, 0, 100, 100), click = true), ScreenNode("Button", "Home", "", "", listOf(0, 200, 100, 300), click = true))
        phone.after = { done -> if (done == "tap 0") nodes = listOf(ScreenNode("EditText", "", "Search places", "", listOf(0, 0, 900, 100), edit = true, focused = true)) }
        assertEquals("search for coffee", at(Instant.Search("coffee")))
        assertEquals(listOf("tap 0", "fill coffee", "key Enter"), phone.done)
    }

    @Test fun aSearchNeverSendsAMessage() {
        phone.nodes = listOf(ScreenNode("EditText", "", "", "input", listOf(0, 1800, 800, 2000), edit = true, focused = true), ScreenNode("Button", "Send", "", "", listOf(800, 1800, 1000, 2000), click = true))
        at(Instant.Search("coffee"))
        assertFalse(phone.done.any { "Enter" in it })
    }

    @Test fun severalStepsRunUntilOneNeedsAYes() {
        val did = ArrayList<String>()
        val played = runBlocking { hands.several(listOf(Instant.Scroll("down", 2), Instant.Type("on my way"), Instant.Tap("send"), Instant.Go("back")), { emptyList() }, did) }
        assertTrue(played.asks)
        assertEquals("Send", played.stopped)
        assertEquals(listOf("scroll down 2 times", "type on my way"), did)
        assertEquals(listOf("scroll Down", "scroll Down", "type on my way"), phone.done)
    }

    @Test fun aStepWaitsForItsButtonToAppear() {
        phone.after = { done -> if (done == "open") nodes = nodes + ScreenNode("Button", "Directions", "", "", listOf(0, 600, 200, 700), click = true) }
        val played = runBlocking { hands.several(listOf(Instant.Open("maps"), Instant.Tap("directions")), { listOf("Maps") }) }
        assertNull(played.stopped)
        assertEquals(listOf("open Maps", "tap 4"), phone.done)
        phone.done.clear()
        assertEquals("the next button isn't on the screen", runBlocking { hands.several(listOf(Instant.Tap("nowhere")), { emptyList() }) }.stopped)
    }

    @Test fun aNumberTapsOnlyWhatItWasShownOn() {
        assertNull("no numbers are up", at(Instant.Number(2)))
        val marks = runBlocking { hands.numbers(true) }!!
        assertEquals(listOf("0", "1", "2"), marks.map { it.label })
        assertEquals("tap Photos", at(Instant.Number(2)))
        assertNull("sending asks, by number too", at(Instant.Number(1)))
        assertNull(at(Instant.Number(3)))
        runBlocking { hands.numbers(false) }
        clock += 10_000
        assertNull(at(Instant.Number(2)))
        assertEquals(listOf("tap 2"), phone.done)
    }

    @Test fun scrollingOnIsntTakenForWhatGeminiJustDid() {
        run("scroll", "direction" to "down")
        repeat(3) { assertTrue(runBlocking { hands.scrolls("down") }) }
        run("scroll", "direction" to "down")
        assertEquals(5, phone.done.size)
    }

    private fun moves() {
        phone.nodes = phone.nodes.map { it.copy(text = it.text + ".") }
    }

    private fun again(vararg words: String) = runBlocking { hands.again(words.toList()) }

    @Test fun whatGoesOnFlicksAListThatWontScrollAnyOtherWay() {
        phone.scrolls = false
        phone.swiped = ::moves
        repeat(3) { assertNull(again("scroll", "down")) }
        assertEquals(listOf("swipe", "swipe", "swipe"), phone.done)
    }

    @Test fun whatGoesOnFlicksAListThatOnlySaysItScrolled() {
        phone.swiped = ::moves
        assertNull(again("scroll", "down"))
        assertNull(again("scroll", "down"))
        assertEquals(listOf("scroll Down", "swipe"), phone.done)
    }

    @Test fun whatGoesOnSaysWhenNothingMovesAnyMore() {
        assertNull(again("scroll", "down"))
        repeat(3) { assertEquals(Hands.STILL, again("scroll", "down")) }
    }

    @Test fun aListThatOnlySpringsBackHasntMoved() {
        var bounce = 0
        phone.scrolled = {
            bounce = 40 - bounce
            phone.nodes = phone.nodes.map { n -> n.copy(bounds = n.bounds.mapIndexed { i, b -> if (i % 2 == 1) b + if (bounce > 0) 40 else -40 else b }) }
        }
        phone.swiped = phone.scrolled
        assertNull(again("scroll", "down"))
        repeat(3) { assertEquals(Hands.STILL, again("scroll", "down")) }
    }

    @Test fun whatGoesOnStillAsksFirst() {
        assertEquals(Spot.ASKS + "Send", again("tap", "text", "Send"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun toTheEndStopsWhenNothingMoves() {
        var left = 3
        phone.after = {}
        val page = phone.nodes
        phone.scrolled = { if (left-- > 0) phone.nodes = page.map { it.copy(text = it.text + left) } }
        assertEquals("scroll to the bottom", at(Instant.ToTheEnd("down")))
        assertEquals(4, phone.done.size)
    }

    @Test fun aChainWaitsForAButtonThatComesLater() {
        val before = phone.nodes
        var reads = 0
        phone.after = { done -> if (done == "open") reads = 0 }
        phone.onRead = { if (++reads == 4) nodes = before + ScreenNode("Button", "Directions", "", "", listOf(0, 600, 200, 700), click = true) }
        assertEquals("done", run("steps", "steps" to JSONArray(listOf("open Maps", "tap Directions"))).getString("result"))
        assertEquals(listOf("open Maps", "tap 4"), phone.done)
        assertTrue("a first step doesn't wait", "Nowhere" in run("tap", "target" to "Nowhere").getString("error"))
    }

    @Test fun aGameNeedsThePicture() {
        phone.nodes = emptyList()
        val outcome = runBlocking { hands.run("tap", JSONObject().put("target", "500 850")) }
        assertTrue(outcome.picture)
        assertEquals(listOf("tap 500 1699"), phone.done)
    }

    private fun learnt(
        request: String,
        vararg calls: Pair<String, String>,
    ): Route {
        habits.heard(request, "a.home")
        for ((name, target) in calls) run(name, (if (name == "open_app") "name" else "target") to target)
        habits.turnOver()
        habits.heard("thanks", "a.chat")
        return learned.last()
    }

    private fun button(
        label: String,
        on: Boolean? = null,
    ) = ScreenNode("Button", label, "", "", listOf(0, 0, 200, 200), click = true, checked = on)

    @Test fun whatItDidByNumberIsReplayedByName() {
        phone.after = { if (it == "open") nodes = listOf(button("Display"), button("Sound")) else if (it == "tap 0") nodes = listOf(button("Wallpaper"), button("Dark theme", on = false)) }
        val route = learnt("turn on dark mode", "open_app" to "Settings", "tap" to "0", "tap" to "1")
        assertEquals("open Settings, tap Display, tap Dark theme", route.shown)
        assertEquals(false, route.steps[2].was)

        phone.done.clear()
        phone.after = { if (it == "open") nodes = listOf(button("Sound"), button("Display")) else if (it == "tap 1") nodes = listOf(button("Dark theme", on = false)) }
        val played = runBlocking { hands.replay(route.steps) }
        assertNull(played.stopped)
        assertEquals(listOf("open Settings", "tap 1", "tap 0"), phone.done)

        phone.done.clear()
        phone.after = { if (it == "open") nodes = listOf(button("Display")) else nodes = listOf(button("Dark theme", on = true)) }
        assertEquals(3, runBlocking { hands.replay(route.steps) }.did.size)
        assertEquals("it's on already, so it isn't turned off", listOf("open Settings", "tap 0"), phone.done)
    }

    @Test fun aReplayStopsBeforeAnythingSensitiveAndWhenItsLost() {
        val send = listOf(RouteStep(listOf("tap", "text", "Photos")), RouteStep(listOf("tap", "text", "Send")))
        val played = runBlocking { hands.replay(send) }
        assertTrue(played.asks)
        assertEquals("Send", played.stopped)
        assertEquals(listOf("tap 2"), phone.done)
        val lost = runBlocking { hands.replay(listOf(RouteStep(listOf("tap", "text", "Archive")))) }
        assertFalse(lost.asks)
        assertTrue(lost.did.isEmpty())
        assertTrue(clock in 3_500..5_000)
    }

    private val order = listOf(RouteStep(listOf("open", "Chat")), RouteStep(listOf("tap", "text", "Photos")))

    @Test fun aShownTaskWaitsForAnAppThatIsStillLoading() {
        val loaded = phone.nodes
        phone.after = { if (it == "open") nodes = listOf(ScreenNode("ProgressBar", "", "", "", listOf(400, 900, 600, 1100))) }
        phone.onRead = { if (clock > 11_000) nodes = loaded }
        assertNull(runBlocking { hands.replay(order, patient = true) }.stopped)
        assertEquals("no back and no second start", listOf("open Chat", "tap 2"), phone.done)
        assertTrue("$clock", clock in 11_000..12_000)
    }

    @Test fun aShownTaskWaitsForItsAppToComeUp() {
        val loaded = phone.nodes
        phone.app = ScreenApp("a.home", "Home")
        phone.after = { if (it == "open") nodes = listOf(button("Search")) }
        phone.onRead = {
            if (clock > 9_000) {
                app = ScreenApp("a.chat", "Chat")
                nodes = loaded
            }
        }
        assertNull(runBlocking { hands.replay(order, patient = true) }.stopped)
        assertEquals(listOf("open Chat", "tap 2"), phone.done)
    }

    @Test fun anotherPageOfTheAppIsLeftSoonAndAnEmptyOneInTheEnd() {
        phone.after = { if (it == "open") nodes = listOf(button("Sound")) }
        assertTrue(runBlocking { hands.replay(order, patient = true) }.stopped != null)
        assertTrue("$clock", clock < 13_000)
        clock = 0
        phone.done.clear()
        phone.after = { if (it == "open") nodes = emptyList() }
        assertTrue(runBlocking { hands.replay(order, patient = true) }.stopped != null)
        assertTrue("$clock", clock in 15_000..40_000)
    }

    @Test fun whatNeededAYesIsLeftOutOfWhatItRemembers() {
        allow = true
        habits.heard("show my photos and send", "a.home")
        run("tap", "target" to "Photos")
        run("tap", "target" to "Send", "confirmed" to true)
        habits.turnOver()
        habits.end()
        assertEquals("tap Photos", learned.single().shown)
        assertTrue(learned.single().more)
    }

    @Test fun aGamesButtonIsRememberedByItsLookAndMovesGoInABlink() {
        fun game(at: Int) =
            Pixels(320, 640, IntArray(320 * 640) { i ->
                val x = i % 320
                val y = i / 320
                if (x in at..at + 70 && y in 520..560) (if ((x - at) / 14 % 2 == (y - 520) / 14 % 2) 0xffffff else 0xc02020) else 0x204020
            })
        phone.nodes = emptyList()
        phone.picture = game(120)
        habits.heard("start a round", "a.game")
        hands.let { h -> runBlocking { h.run("steps", JSONObject().put("steps", JSONArray(listOf("tap 48% 84%", "tap 48% 84%", "tap 48% 84%")))) } }
        assertEquals(listOf(70L, 70L), naps)
        habits.turnOver()
        habits.end()
        val route = learned.single()
        assertEquals(3, route.steps.count { it.sight != null })

        phone.done.clear()
        phone.picture = game(180)
        assertNull(runBlocking { hands.replay(route.steps.take(1)) }.stopped)
        val x = phone.done.single().split(' ')[1].toInt()
        assertTrue("$x", x in 640..700)
        phone.picture = Pixels(320, 640, IntArray(320 * 640) { 0x204020 })
        assertEquals("the next button isn't on the screen", runBlocking { hands.replay(route.steps.take(1)) }.stopped)
    }

    @Test fun drawingsFindWhatTheyPointAt() {
        run("draw", "marks" to JSONArray().put(JSONObject().put("shape", "arrow").put("target", "50% 50%").put("to", "Photos").put("label", "here")))
        assertEquals(Mark(Mark.Shape.Arrow, listOf(445, 945, 555, 1055), listOf(0, 0, 200, 200), "here"), drawn.single())
        assertTrue(run("draw", "marks" to JSONArray().put(JSONObject().put("target", "nowhere"))).has("error"))
        run("draw", "marks" to JSONArray())
        assertTrue(drawn.isEmpty())
    }
}
