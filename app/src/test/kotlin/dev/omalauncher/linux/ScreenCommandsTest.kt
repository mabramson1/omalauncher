package dev.omalauncher.linux

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCommandsTest {
    private val chat = ScreenApp("org.chat", "Chat")
    private val own = ScreenApp("dev.omalauncher", "Omalauncher")

    private class FakeScreen(
        var app: ScreenApp,
    ) : ScreenControl {
        val done = ArrayList<String>()
        var focusedField = true
        var asides = 0
        var settles = 0
        var lockedNow = false

        var lockAfterReads: Int? = null

        override fun locked() = lockedNow || lockAfterReads?.let { reads >= it } == true

        override suspend fun aside() {
            asides++
        }

        var extra = emptyList<ScreenNode>()
        var reads = 0

        var blank = false
        var pages = emptyList<String>()
        var page = 0

        private fun onPage() = pages.getOrNull(page)?.let { listOf(ScreenNode("TextView", it, "", "", listOf(0, 0, 10, 10))) }.orEmpty()

        override suspend fun read() =
            ScreenView(
                app,
                1080,
                2400,
                keyboard = false,
                nodes =
                    listOf(
                        ScreenNode("Button", "Send", "", "send", listOf(900, 2200, 1060, 2300), click = true),
                        ScreenNode("EditText", "", "Message", "input", listOf(0, 2200, 880, 2300), edit = true, focused = true),
                    ).filterNot { blank } + extra + onPage(),
            ).also { reads++ }.takeIf { withheld == null }

        var words = emptyList<ScreenNode>()

        override suspend fun written(
            view: ScreenView,
            on: Pixels?,
        ) = if (view.pictureOnly && words.isNotEmpty()) view.with(words, words.indices.map { it + 900 }) else view

        var withheld: String? = null

        override fun hidden() = withheld

        override fun size() = 1080 to 2400

        var frontApp: ScreenApp? = null
        var changedAgo = Long.MAX_VALUE

        override fun front() = frontApp

        override fun frontChangedAgo() = changedAgo

        override suspend fun shot() = ScreenShot(byteArrayOf(1, 2, 3), 1080, 2400)

        override fun nodeApp(id: Int) = app.takeIf { id in 0..1 + extra.size || id - 900 in words.indices }

        override fun appAt(
            x: Int,
            y: Int,
        ) = app.takeIf { x < 1080 && y < 2400 }

        override suspend fun inputApp() = app.takeIf { focusedField }

        override suspend fun tap(id: Int) =
            true.also {
                done += "tap $id"
                if (tapsFocus) focusedId = id
            }

        override suspend fun tap(
            x: Int,
            y: Int,
        ) = true.also { done += "tap $x $y" }

        var scrollsLeft = 1

        override fun scrollApp(id: Int?) = app.takeIf { id == null || id == 0 }

        override suspend fun scroll(
            id: Int?,
            way: ScrollWay,
        ): Boolean {
            if (pages.isEmpty()) return (scrollsLeft-- > 0).also { if (it) done += "scroll $id $way" }
            val to = if (way == ScrollWay.Down) page + 1 else page - 1
            return (to in pages.indices).also { if (it) page = to }
        }

        var wholeTree = false

        override fun reveal(text: String): ScreenReveal {
            if (!wholeTree) return ScreenReveal.NotListed
            page = pages.indexOf(text).takeIf { it >= 0 } ?: return ScreenReveal.NotOnThePage
            done += "reveal $text"
            return ScreenReveal.Shown
        }

        override fun field(id: Int) = id == 1 || extra.getOrNull(id - 2)?.edit == true

        var focusedId = 1
        var tapsFocus = true

        override fun focused(id: Int) = focusedId == id

        override suspend fun swipe(
            from: Pair<Int, Int>,
            to: Pair<Int, Int>,
            ms: Long,
        ) = true.also { done += "swipe $from $to $ms" }

        override suspend fun drag(
            from: Pair<Int, Int>,
            to: Pair<Int, Int>,
            pressMs: Long,
            ms: Long,
        ) = true.also { done += "drag $from $to $pressMs" }

        override suspend fun hold(id: Int) = true.also { done += "hold $id" }

        override suspend fun hold(
            x: Int,
            y: Int,
        ) = true.also { done += "hold $x $y" }

        var oldAndroid = false

        override suspend fun open(target: String) = if (target == "Nope") "no app is called Nope" else null.also { done += "open $target" }

        override fun type(text: String) = true.also { done += "type $text" }

        override fun fill(text: String) = true.also { done += "fill $text" }

        var android10 = false

        override fun key(key: ScreenKey) = if ((oldAndroid && key != ScreenKey.Enter) || android10) null else true.also { done += "key $key" }

        override fun go(place: ScreenPlace) = true.also { done += place.name.lowercase() }

        override suspend fun zoom(
            into: Boolean,
            x: Int,
            y: Int,
        ) = true.also { done += "zoom $into $x $y" }

        override fun set(
            id: Int,
            value: Float,
        ) = true.also { done += "set $id $value" }

        override suspend fun settle() {
            settles++
        }
    }

    private val screen = FakeScreen(chat)

    @Test fun wordsOnAPictureAreListedTappedAndWaitedFor() {
        screen.blank = true
        screen.words = listOf(ScreenNode("Word", "Play Hand", "", "", listOf(100, 2000, 300, 2060), click = true, pictured = true))
        val listed = run("dump")
        assertTrue(listed, listed.startsWith("ok") && "\"id\":900" in listed && "Play Hand" in listed && "read off the picture" in listed)
        assertTrue(run("tap", "Play Hand").startsWith("ok"))
        assertTrue(run("tap", "900").startsWith("ok"))
        assertTrue(run("wait", "play hand", "1").startsWith("ok"))
        assertTrue(run("tap", "Discard").startsWith("error"))
        assertEquals(listOf("tap 900", "tap 900"), screen.done)
    }

    private val asked = ArrayList<ScreenApp>()
    private var answer = ScreenAnswer.Yes
    private val saved = HashMap<String, ByteArray>()
    private var clock = 1234L
    private var whileAsked: () -> Unit = {}

    private fun commands(
        declared: Boolean = true,
        on: Boolean = true,
    ) = ScreenCommands(
        declared,
        { screen.takeIf { on } },
        { app ->
            asked += app
            whileAsked()
            answer
        },
        save = { path, png -> path.also { saved[it] = png } },
        now = { clock },
        sleep = { clock += it },
    )

    private fun run(
        vararg args: String,
        declared: Boolean = true,
        on: Boolean = true,
    ) = runBlocking { commands(declared, on).run(args.toList()).text }

    @Test fun aSavedTaskRunsAgainByTheTextOnItsButtons() {
        val dir = kotlin.io.path.createTempDirectory("tasks").toFile()
        val tasks = ScreenTasks(dir)
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, tasks = tasks)
        runBlocking {
            c.run(listOf("tap", "1"))
            c.run(listOf("open", "org.chat"))
            c.run(listOf("tap", "0"))
            c.run(listOf("type", "on my way"))
            assertTrue(c.run(listOf("save", "say hi")).text.startsWith("ok"))
        }
        assertEquals(listOf(listOf("open", "org.chat"), listOf("tap", "text", "Send"), listOf("type", "on my way")), tasks.steps("say hi"))
        val first = screen.done.drop(1)
        screen.done.clear()
        assertTrue(runBlocking { c.run(listOf("run", "say hi")) }.text.startsWith("ok"))
        assertEquals(first, screen.done)
        assertEquals("[{\"name\":\"say hi\",\"steps\":3}]", runBlocking { c.run(listOf("tasks")) }.text.substringAfter("\n"))
        dir.deleteRecursively()
    }

    @Test fun aTaskStopsAtTheStepThatNoLongerFits() {
        val dir = kotlin.io.path.createTempDirectory("tasks").toFile()
        val tasks = ScreenTasks(dir).also { it.save("gone", listOf(listOf("tap", "text", "Checkout"))) }
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, tasks = tasks)
        val answer = runBlocking { c.run(listOf("run", "gone")) }.text
        assertTrue(answer, answer.startsWith("error: task \"gone\" stopped at step 1 of 1 (tap text Checkout): nothing on the screen says"))
        assertTrue(screen.done.isEmpty())
        assertTrue(runBlocking { c.run(listOf("save", "../x")) }.text.startsWith("usage"))
        dir.deleteRecursively()
    }

    @Test fun doRunsStepsInOneGoAndListsTheScreenAfter() {
        val answer = run("do", "tap Send", "type \"on my way\"", "key enter")
        assertTrue(answer, answer.startsWith("ok\n{") && answer.contains("\"nodes\""))
        assertEquals(listOf("tap 0", "type on my way", "key Enter"), screen.done)
        val stopped = run("do", "tap Nothing", "type hi")
        assertTrue(stopped, stopped.startsWith("error: step 1 of 2 (tap Nothing) didn't work"))
        assertEquals(3, screen.done.size)
        assertTrue(run("do", "dump").startsWith("usage"))
        assertTrue(run("do", "type 'unclosed").startsWith("usage"))
    }

    @Test fun stepsSplitLikeAShell() {
        assertEquals(listOf("type", "on my way"), splitStep("type \"on my way\""))
        assertEquals(listOf("fill", "Search", "it's"), splitStep("fill Search \"it's\""))
        assertEquals(listOf("tap", "text", "7"), splitStep("  tap   text 7 "))
        assertEquals(null, splitStep("type 'x"))
    }

    @Test fun thePlayBuildSaysItCant() {
        assertEquals("error: " + ScreenCommands.NOT_HERE, run("tap", "1", declared = false))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun anOffServiceIsDenied() {
        assertEquals("denied: " + ScreenCommands.OFF, run(on = false))
    }

    @Test fun nothingWhileLocked() {
        screen.lockedNow = true
        for (args in listOf(arrayOf<String>(), arrayOf("shot"), arrayOf("tap", "0"), arrayOf("home"))) {
            assertEquals("error: " + ScreenCommands.LOCKED, run(*args))
        }
        assertTrue(screen.done.isEmpty())
        assertTrue(asked.isEmpty())
        assertEquals(0, screen.asides)
    }

    @Test fun anUnknownWordIsAUsageError() {
        assertTrue(run("pinch").startsWith("usage: screen: one of dump, shot"))
    }

    @Test fun dumpIsTheDefaultAndNumbersTheNodes() {
        val text = run()
        assertTrue(text, text.startsWith("ok\n"))
        assertTrue(text, text.contains("\"app\":\"org.chat\""))
        assertTrue(text, text.contains("{\"id\":0,\"role\":\"Button\",\"text\":\"Send\",\"res\":\"send\",\"bounds\":[900,2200,1060,2300],\"click\":true}"))
        assertTrue(text, text.contains("{\"id\":1,\"role\":\"EditText\",\"desc\":\"Message\",\"res\":\"input\",\"bounds\":[0,2200,880,2300],\"edit\":true,\"focused\":true}"))
        assertTrue(asked.isEmpty())
        assertEquals(1, screen.asides)
        assertEquals(0, screen.settles)
    }

    @Test fun tappingInAnAppAsksForItAndWaitsForTheScreen() {
        assertEquals("ok", run("tap", "0"))
        assertEquals(listOf(chat), asked)
        assertEquals(listOf("tap 0"), screen.done)
        assertEquals(1, screen.settles)
    }

    @Test fun aNoStopsTheTap() {
        answer = ScreenAnswer.No
        assertEquals("denied: the user was asked and said no to you using Chat", run("tap", "0"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun noAnswerStopsTheTapAndDoesntCountAsANo() {
        answer = ScreenAnswer.Unanswered
        assertEquals("denied: the user was asked whether you may use Chat and didn't answer in time; the next try asks again", run("tap", "0"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun aServiceThatWentOffCantAsk() {
        answer = ScreenAnswer.NotAsked
        assertEquals("denied: " + ScreenCommands.OFF, run("tap", "0"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun theLauncherItselfIsAskedForToo() {
        screen.app = own
        assertEquals("ok", run("tap", "500", "100"))
        assertEquals(listOf(own), asked)
        assertEquals(listOf("tap 500 100"), screen.done)
    }

    @Test fun commandsRunOneAtATime() =
        runBlocking {
            val answer = CompletableDeferred<ScreenAnswer>()
            val commands = ScreenCommands(true, { screen }, { answer.await() }, save = { path, _ -> path })
            val first = async { commands.run(listOf("tap", "0")) }
            val second = async { commands.run(listOf("back")) }
            delay(50)
            assertTrue(screen.done.isEmpty())
            answer.complete(ScreenAnswer.Yes)
            first.await()
            second.await()
            assertEquals(listOf("tap 0", "back"), screen.done)
        }

    @Test fun nothingHappensWhenTheScreenChangedWhileAsking() {
        whileAsked = { screen.app = own }
        assertEquals("error: the screen changed while the user was asked; list it again and retry", run("tap", "0"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun nothingHappensWhenThePhoneLockedWhileAsking() {
        whileAsked = { screen.lockedNow = true }
        assertEquals("error: " + ScreenCommands.LOCKED, run("type", "hi"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun waitStopsWhenThePhoneLocks() {
        screen.lockAfterReads = 2
        assertEquals("error: " + ScreenCommands.LOCKED, run("wait", "Delivered", "10"))
        assertEquals(2, screen.reads)
    }

    @Test fun aGoneNodeSaysToReadAgain() {
        assertTrue(run("tap", "7").startsWith("error: no such node"))
        assertTrue(asked.isEmpty())
    }

    @Test fun tapTakesAnIdOrAPoint() {
        assertTrue(run("tap").startsWith("usage:"))
        assertTrue(run("tap", "").startsWith("usage:"))
        assertTrue(run("tap", "1", "a").startsWith("usage:"))
        assertTrue(run("tap", "1", "2", "3").startsWith("usage:"))
        assertTrue(run("tap", "-1").startsWith("usage:"))
    }

    @Test fun scrollGoesOneWayInAListAndAsks() {
        assertEquals("ok", run("scroll", "down"))
        assertEquals(listOf(chat), asked)
        assertEquals("error: it doesn't scroll further up", run("scroll", "up", "0"))
        assertEquals(listOf("scroll null Down"), screen.done)
        assertEquals(1, screen.settles)
    }

    @Test fun scrollNeedsAWayAndAScrollingNode() {
        assertTrue(run("scroll").startsWith("usage:"))
        assertTrue(run("scroll", "sideways").startsWith("usage:"))
        assertTrue(run("scroll", "down", "x").startsWith("usage:"))
        assertTrue(run("scroll", "down", "0", "1").startsWith("usage:"))
        assertTrue(run("scroll", "down", "1").startsWith("error: node 1 doesn't scroll"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun aDragCarriesSomethingAndHoldsItFirstWhenAsked() {
        assertEquals("ok", run("drag", "10%", "50%", "90%", "50%"))
        assertEquals("ok", run("drag", "100", "200", "300", "400", "hold"))
        assertEquals(listOf("drag 100", "drag 700"), screen.done.map { it.substringBefore(" (") + " " + it.substringAfterLast(' ') })
        assertTrue(run("drag", "1", "2", "3", "4", "5").startsWith("usage: screen drag"))
        assertTrue(run("drag", "1", "2", "hold").startsWith("usage: screen drag"))
    }

    @Test fun swipeTakesTwoPointsAndATime() {
        assertEquals("ok", run("swipe", "500", "1800", "500", "600"))
        assertEquals("ok", run("swipe", "900", "1000", "100", "1000", "800"))
        assertEquals(listOf("swipe (500, 1800) (500, 600) 300", "swipe (900, 1000) (100, 1000) 800"), screen.done)
        assertTrue(run("swipe", "1", "2", "3").startsWith("usage:"))
        assertTrue(run("swipe", "1", "2", "3", "4", "10").startsWith("usage: screen swipe: the time"))
        assertEquals("error: nothing at 2000,5", run("swipe", "2000", "5", "1", "1"))
    }

    @Test fun typingNeedsAField() {
        screen.focusedField = false
        assertEquals("error: no text field has the focus; tap one first", run("type", "hi"))
        screen.focusedField = true
        assertEquals("ok", run("type", "hi there"))
        assertEquals("ok", run("enter"))
        assertEquals("ok", run("fill", "new"))
        assertEquals(listOf("type hi there", "key Enter", "fill new"), screen.done)
    }

    @Test fun aTapFindsTheNodeByItsText() {
        assertEquals("ok", run("tap", "send"))
        assertEquals("ok", run("hold", "mess"))
        assertEquals(listOf("tap 0", "hold 1"), screen.done)
        assertEquals("error: nothing on the screen says \"Call\"", run("tap", "Call"))
    }

    @Test fun aFieldIsListedAndFoundByItsLabel() {
        screen.extra = listOf(ScreenNode("EditText", "Ada", "", "", listOf(0, 0, 10, 10), edit = true, label = "Name"), ScreenNode("TextView", "Name", "", "", listOf(0, 0, 10, 10)))
        assertTrue(run().contains("\"text\":\"Ada\",\"label\":\"Name\""))
        assertEquals("ok", run("tap", "name"))
        assertEquals(listOf("tap 2"), screen.done)
    }

    @Test fun aNodeSaysItsStateAndThatItsDisabled() {
        screen.extra = listOf(ScreenNode("Button", "Buy", "", "", listOf(0, 0, 10, 10), state = "sold out", disabled = true))
        assertTrue(run().contains("\"text\":\"Buy\",\"state\":\"sold out\",\"bounds\":[0,0,10,10],\"disabled\":true}"))
    }

    @Test fun aNumberIsAnIdUnlessCalledText() {
        screen.extra = listOf(ScreenNode("Button", "0", "", "", listOf(0, 0, 10, 10), click = true))
        assertEquals("ok", run("tap", "0"))
        assertEquals("ok", run("tap", "text", "0"))
        assertEquals("ok", run("hold", "text", "0"))
        assertEquals(listOf("tap 0", "tap 2", "hold 2"), screen.done)
        assertEquals("error: nothing on the screen says \"9\"", run("tap", "text", "9"))
        assertTrue(run("tap", "text", " ").startsWith("usage:"))
    }

    @Test fun aTextOnSeveralNodesPrefersTheOneThatTaps() {
        screen.extra = listOf(ScreenNode("TextView", "Send", "", "", listOf(0, 0, 10, 10)))
        assertEquals("ok", run("tap", "Send"))
        assertEquals(listOf("tap 0"), screen.done)
        screen.extra = listOf(ScreenNode("Button", "Send later", "", "", listOf(0, 0, 10, 10), click = true))
        assertEquals("ok", run("tap", "Send"))
        screen.extra = listOf(ScreenNode("Button", "send", "", "", listOf(0, 0, 10, 10), click = true))
        assertEquals("error: several nodes say \"Send\": 0 \"Send\", 2 \"send\"; tap one by its id", run("tap", "Send"))
    }

    @Test fun holdTakesWhatTapTakes() {
        assertEquals("ok", run("hold", "1"))
        assertEquals("ok", run("hold", "40", "50"))
        assertEquals(listOf("hold 1", "hold 40 50"), screen.done)
        assertEquals(listOf(chat), asked.distinct())
    }

    @Test fun openNeedsNoAskingAndSaysWhatsMissing() {
        assertEquals("ok", run("open", "Signal"))
        assertEquals("ok", run("open", "https://example.com"))
        assertEquals("error: no app is called Nope", run("open", "Nope"))
        assertTrue(run("open").startsWith("usage:"))
        assertTrue(asked.isEmpty())
        assertEquals(listOf("open Signal", "open https://example.com"), screen.done)
    }

    @Test fun keysByName() {
        assertEquals("ok", run("key", "tab"))
        assertEquals("ok", run("key", "backspace"))
        assertTrue(run("key", "f13").startsWith("usage: screen key <key>: one of enter, tab"))
        screen.oldAndroid = true
        assertEquals("error: Android 13 or later sends tab; this phone is older", run("key", "tab"))
        assertEquals("ok", run("key", "enter"))
        screen.android10 = true
        assertEquals("error: Android 11 or later sends enter; this phone is older", run("key", "enter"))
        assertEquals(listOf("key Tab", "key Backspace", "key Enter"), screen.done)
    }

    @Test fun waitReturnsTheNodeOnceItShows() {
        val text = run("wait", "Message")
        assertEquals("ok\n{\"id\":1,\"role\":\"EditText\",\"desc\":\"Message\",\"res\":\"input\",\"bounds\":[0,2200,880,2300],\"edit\":true,\"focused\":true}", text)
        assertEquals(0, screen.settles)
    }

    @Test fun waitPrefersTheNodeClosestToTheText() {
        screen.extra =
            listOf(
                ScreenNode("ScrollView", "Internet Use Wi-Fi Wi-Fi hotspot", "", "", listOf(0, 0, 1080, 2000), scroll = true),
                ScreenNode("TextView", "Wi-Fi hotspot", "", "", listOf(0, 300, 1080, 400)),
                ScreenNode("TextView", "Use Wi-Fi", "", "", listOf(0, 100, 1080, 200)),
            )
        assertTrue(run("wait", "Wi-Fi").startsWith("ok\n{\"id\":4,"))
    }

    @Test fun aWindowThatHidesItsContentsIsForTheUser() {
        screen.withheld = "Allow Chat to send you notifications?"
        val said = "error: the window in front (\"Allow Chat to send you notifications?\") keeps its contents from agents"
        for (args in listOf(arrayOf("dump"), arrayOf("tap", "Allow"), arrayOf("wait", "Send", "1"), arrayOf("tap", "5000", "5000"))) {
            assertTrue(args.joinToString(" "), run(*args).startsWith(said))
        }
        assertTrue(screen.done.isEmpty())
    }

    @Test fun waitGivesUpAfterItsTime() {
        assertEquals("error: nothing said \"Delivered\" within 3 s", run("wait", "Delivered", "3"))
        assertEquals(7, screen.reads)
        assertTrue(run("wait", "x", "0").startsWith("usage:"))
        assertTrue(run("wait").startsWith("usage:"))
    }

    @Test fun backAndHomeAskNoOne() {
        assertEquals("ok", run("back"))
        assertEquals("ok", run("home"))
        assertTrue(asked.isEmpty())
        assertTrue(run("back", "x").startsWith("usage:"))
    }

    @Test fun theShadeQuickSettingsAndRecentsAskNoOne() {
        for (place in listOf("notifications", "quick", "recents")) assertEquals("ok", run(place))
        assertEquals(listOf("notifications", "quick", "recents"), screen.done)
        assertEquals(3, screen.settles)
        assertTrue(asked.isEmpty())
    }

    @Test fun zoomGoesAroundAPointOrTheMiddle() {
        assertEquals("ok", run("zoom", "in"))
        assertEquals("ok", run("zoom", "out", "100", "200"))
        assertEquals(listOf("zoom true 540 1200", "zoom false 100 200"), screen.done)
        assertEquals(listOf(chat), asked.distinct())
        for (args in listOf(arrayOf("zoom"), arrayOf("zoom", "up"), arrayOf("zoom", "in", "1"), arrayOf("zoom", "in", "1", "x"))) {
            assertTrue(run(*args).startsWith("usage:"))
        }
    }

    @Test fun setMovesASliderByIdOrText() {
        screen.extra = listOf(ScreenNode("SeekBar", "", "Media volume", "", listOf(0, 0, 10, 10), range = ScreenRange(0f, 25f, 5f)))
        assertTrue(run().contains("\"range\":[0,25,5]"))
        assertEquals("ok", run("set", "2", "12"))
        assertEquals("ok", run("set", "media volume", "7.5"))
        assertEquals(listOf("set 2 12.0", "set 2 7.5"), screen.done)
        for (args in listOf(arrayOf("set"), arrayOf("set", "2"), arrayOf("set", "2", "half"), arrayOf("set", "2", "NaN"))) {
            assertTrue(run(*args).startsWith("usage:"))
        }
    }

    @Test fun setSkipsTheTextNextToTheSlider() {
        screen.extra = listOf(ScreenNode("TextView", "Alarm", "", "", listOf(0, 0, 10, 10)), ScreenNode("SeekBar", "", "Alarm,", "", listOf(0, 0, 10, 10), range = ScreenRange(1f, 7f, 5f)))
        assertEquals("ok", run("set", "Alarm", "3"))
        assertEquals(listOf("set 3 3.0"), screen.done)
    }

    @Test fun scrollToLooksDownThenUp() {
        screen.pages = listOf("Wi-Fi", "Sound", "Display", "About")
        screen.page = 1
        assertTrue(run("scroll", "to", "About").contains("\"text\":\"About\""))
        assertEquals(3, screen.page)
        assertTrue(run("scroll", "to", "wi-fi").contains("\"text\":\"Wi-Fi\""))
        assertEquals(0, screen.page)
        assertEquals("error: nothing says \"Nope\", from the list's top to its end", run("scroll", "to", "Nope"))
        assertTrue(run("scroll", "to").startsWith("usage:"))
    }

    @Test fun scrollToCrossesABlankStretch() {
        screen.pages = listOf("Top", "", "", "", "", "", "Send request")
        assertTrue(run("scroll", "to", "Send request").startsWith("ok\n"))
        assertEquals(6, screen.page)
    }

    @Test fun scrollToJumpsToATextTheAppAlreadyLists() {
        screen.pages = List(60) { "Part $it" }
        screen.wholeTree = true
        assertTrue(run("scroll", "to", "Part 59").contains("\"text\":\"Part 59\""))
        assertEquals(listOf("reveal Part 59"), screen.done)
    }

    @Test fun scrollToDoesntSearchAWebPageTwice() {
        screen.pages = List(60) { "Part $it" }
        screen.wholeTree = true
        assertEquals("error: nothing on the page says \"Nope\"; a section that's folded up may", run("scroll", "to", "Nope"))
        assertEquals(0, screen.page)
    }

    @Test fun fillTakesAFieldByIdOrLabel() {
        screen.extra = listOf(ScreenNode("TextView", "Email", "", "", listOf(0, 0, 10, 10)), ScreenNode("EditText", "", "", "", listOf(0, 0, 10, 10), edit = true, label = "Email"))
        assertEquals("ok", run("fill", "Email", "eva@example.org"))
        assertEquals("ok", run("type", "1", "hi"))
        assertEquals("ok", run("type", "1", " there"))
        assertEquals(listOf("tap 3", "fill eva@example.org", "tap 1", "type hi", "type  there"), screen.done)
        assertTrue(run("fill", "Phone", "1").startsWith("error: nothing on the screen says \"Phone\""))
        assertTrue(run("fill", "a", "b", "c").startsWith("usage:"))
    }

    @Test fun aFieldThatDoesntTakeTheFocusIsntFilled() {
        screen.tapsFocus = false
        screen.focusedId = 0
        assertEquals("error: 1 didn't take the focus, so nothing was typed; is it a text field?", run("fill", "1", "x"))
        assertEquals(listOf("tap 1"), screen.done)
    }

    @Test fun typingNeverTapsANodeThatIsNoField() {
        assertEquals("error: node 0 is no text field, so nothing was typed; put a text with spaces in quotes", run("type", "0", "tickets"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun aPointIsntTappedWhenTheSameAppShowsSomethingElseAfterTheYes() {
        whileAsked = { screen.extra = listOf(ScreenNode("Button", "Delete", "", "", listOf(0, 0, 10, 10), click = true)) }
        for (args in listOf(arrayOf("tap", "900", "2200"), arrayOf("swipe", "1", "2", "3", "4"), arrayOf("type", "hi"), arrayOf("key", "enter"))) {
            screen.extra = emptyList()
            assertTrue(run(*args).startsWith("error: the screen changed while the user was asked"))
        }
        assertTrue(screen.done.isEmpty())
    }

    @Test fun nothingIsDoneAfterTheScriptGaveUp() {
        whileAsked = { clock += 101_000 }
        assertTrue(run("tap", "0").startsWith("error: the commands before it"))
        assertTrue(screen.done.isEmpty())
    }

    @Test fun scrollToSaysThatThePhoneLocked() {
        screen.pages = List(60) { "Part $it" }
        screen.lockAfterReads = 6
        assertEquals("error: " + ScreenCommands.LOCKED, run("scroll", "to", "Part 59"))
    }

    @Test fun scrollToStopsInTime() {
        screen.pages = List(60) { "Part $it" }
        whileAsked = { clock += 20_000 }
        val text = run("scroll", "to", "Part 59")
        assertTrue(text, text.startsWith("error: ") && screen.page < 10)
    }

    @Test fun scrollToSaysWhenTheListGoesOn() {
        screen.pages = List(60) { "Part $it" }
        assertEquals("error: nothing says \"Part 59\" within 25 scrolls, and the list goes on; its app may have a search", run("scroll", "to", "Part 59"))
    }

    @Test fun scrollToStopsAtANo() {
        screen.pages = listOf("Wi-Fi", "Sound")
        answer = ScreenAnswer.No
        assertTrue(run("scroll", "to", "Sound").startsWith("denied:"))
        assertEquals(1, asked.size)
    }

    @Test fun aWindowThatListsNothingSaysToLook() {
        screen.blank = true
        assertTrue(run().startsWith("error: Chat lists nothing in the window in front; `omalauncher screen shot` shows it"))
    }

    @Test fun aRowsTextIsListedOnce() {
        screen.extra =
            listOf(
                ScreenNode("LinearLayout", "Storage 36% used", "", "", listOf(0, 0, 10, 10), click = true),
                ScreenNode("TextView", "Storage", "", "", listOf(0, 0, 10, 10), parent = 2),
                ScreenNode("TextView", "36% used", "", "", listOf(0, 0, 10, 10), parent = 2),
                ScreenNode("Switch", "", "Storage", "", listOf(0, 0, 10, 10), checked = true, parent = 2),
                ScreenNode("TextView", "Storage", "", "", listOf(0, 0, 10, 10)),
            )
        val text = run()
        assertEquals(text, listOf(0, 1, 2, 5, 6), Regex("\"id\":(\\d+)").findAll(text).map { it.groupValues[1].toInt() }.toList())
        assertEquals("ok", run("tap", "36% used"))
        assertEquals(listOf("tap 4"), screen.done)
    }

    @Test fun aListingHasALinePerNode() {
        val lines = run().lines()
        assertEquals(listOf("ok", "{\"id\":0,", "{\"id\":1,", "]}"), listOf(lines[0], lines[2].take(8), lines[3].take(8), lines[4]))
        assertEquals("]}", lines.last())
    }

    @Test fun aShotGoesToTmpUnlessToldWhere() {
        assertEquals("ok\n{\"path\":\"/tmp/screen-1234.jpg\",\"width\":1080,\"height\":2400}", run("shot"))
        assertEquals("ok\n{\"path\":\"/root/s.png\",\"width\":1080,\"height\":2400}", run("shot", "/root/s.png"))
        assertEquals(setOf("/tmp/screen-1234.jpg", "/root/s.png"), saved.keys)
    }

    @Test fun doInAGameEndsWithAPicture() {
        screen.blank = true
        val text = run("do", "tap 10 20", "tap 30 40")
        assertTrue(text, text.startsWith("ok\n{\"path\":\"/tmp/screen-1234.jpg\""))
        assertTrue(text, text.contains("lists nothing, so this is a picture of it instead"))
        assertEquals(listOf("tap 10 20", "tap 30 40"), screen.done)
    }

    @Test fun aCommandWaitsWhileTheUserIsInAnotherApp() {
        val waits = ArrayList<String?>()
        val game = ScreenApp("org.game", "Game")
        screen.frontApp = game
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = {
            clock += it
            if (clock > 20_000) screen.frontApp = game
        }, waitForUser = { true }, waiting = { waits += it?.label })
        runBlocking {
            assertEquals("ok", c.run(listOf("tap", "1")).text)
            clock += 5_000
            screen.frontApp = ScreenApp("org.mail", "Mail")
            screen.changedAgo = 1_000
            assertEquals("ok", c.run(listOf("tap", "0")).text)
        }
        assertEquals(listOf("Game", null), waits)
        assertTrue(clock > 20_000)
        assertEquals(listOf("tap 1", "tap 0"), screen.done)
    }

    @Test fun stoppingEndsAWaitAndRefusesWhatWasAlreadyAsked() {
        val game = ScreenApp("org.game", "Game")
        screen.frontApp = game
        lateinit var c: ScreenCommands
        c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = {
            clock += it
            if (clock > 12_000) c.stop()
        }, waitForUser = { true })
        runBlocking {
            assertEquals("ok", c.run(listOf("tap", "1")).text)
            clock += 5_000
            screen.frontApp = ScreenApp("org.mail", "Mail")
            screen.changedAgo = 1_000
            assertTrue(c.run(listOf("tap", "0")).text.contains("the user stopped this"))
            clock += 1
            screen.frontApp = game
            assertEquals("ok", c.run(listOf("tap", "0")).text)
        }
        assertEquals(listOf("tap 1", "tap 0"), screen.done)
    }

    @Test fun anAppTheAgentOpenedIsNotTheUserLeaving() {
        screen.frontApp = ScreenApp("org.game", "Game")
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, waitForUser = { true })
        runBlocking {
            c.run(listOf("tap", "1"))
            clock += 5_000
            screen.frontApp = ScreenApp("org.store", "Store")
            screen.changedAgo = 4_500
            assertEquals("ok", c.run(listOf("tap", "0")).text)
        }
    }

    @Test fun notesComeWithTheAppsListingsAndPictures() {
        val dir = java.nio.file.Files.createTempDirectory("notes").toFile()
        val game = ScreenApp("org.chat", "Chat")
        screen.frontApp = game
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, notes = ScreenNotes(dir))
        runBlocking {
            assertTrue(c.run(listOf("note", "Play", "hand", "is", "at", "72%", "90%")).text.contains("\"notes\":[\"Play hand is at 72% 90%\"]"))
            c.run(listOf("note", "Skip the intro with tap 50% 50%"))
            assertTrue(c.run(listOf("dump")).text.contains("\"notes\":[\"Play hand is at 72% 90%\",\"Skip the intro with tap 50% 50%\"]"))
            assertTrue(c.run(listOf("shot")).text.contains("\"notes\":"))
            assertTrue(c.run(listOf("unnote", "1")).text.contains("\"notes\":[\"Skip the intro with tap 50% 50%\"]"))
            assertTrue(c.run(listOf("unnote", "5")).text.startsWith("usage:"))
            assertTrue(c.run(listOf("note")).text.startsWith("usage:"))
        }
        dir.deleteRecursively()
    }

    @Test fun pointsCanBePercentages() {
        screen.blank = true
        assertEquals("ok", run("tap", "50%", "100%"))
        assertEquals("ok", run("swipe", "50%", "80%", "50%", "20%"))
        assertEquals("tap 540 2399", screen.done.first())
        assertTrue(run("tap", "150%", "10%").startsWith("usage:"))
        assertTrue(run("tap", "Play").contains("tap 50% 85%"))
    }

    @Test fun doCanEndWithAShot() {
        val text = run("do", "tap 0", "shot")
        assertTrue(text, text.startsWith("ok\n{\"path\":\"/tmp/screen-1234.jpg\""))
        assertTrue(run("do", "shot", "tap 0").startsWith("usage:"))
    }
    @Test fun aKnownGameGoesStraightToAPicture() {
        screen.blank = true
        screen.frontApp = chat
        val c = commands()
        val first = runBlocking { c.run(listOf("do", "tap 10 20")) }.text
        assertTrue(first, first.contains("Game mode"))
        val firstReads = screen.reads
        val again = runBlocking { c.run(listOf("do", "tap 10 20")) }.text
        assertTrue(again, again.startsWith("ok\n{\"path\"") && again.contains("Game mode"))
        assertEquals(firstReads - 1, screen.reads - firstReads)
    }

    @Test fun undoGoesBackOrClearsWhatWasTyped() {
        screen.extra = listOf(ScreenNode("Button", "Photos", "", "", listOf(0, 0, 10, 10), click = true))
        val c = commands()
        runBlocking {
            c.run(listOf("tap", "2"))
            assertTrue(c.run(listOf("undo")).text.contains("\"did\":\"went back\""))
            c.run(listOf("type", "hi"))
            assertTrue(c.run(listOf("undo")).text.contains("\"did\":\"cleared the field\""))
            assertTrue(c.run(listOf("undo")).text.startsWith("error: nothing done"))
        }
        assertEquals(listOf("tap 2", "back", "type hi", "fill "), screen.done)
        val off = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, useUndo = { false })
        assertTrue(runBlocking { off.run(listOf("undo")) }.text.startsWith("error: undo is off"))
    }

    @Test fun undoTurnsASwitchBackInsteadOfGoingBack() {
        fun wifi(on: Boolean) = listOf(ScreenNode("Switch", "Wi-Fi", "", "", listOf(0, 0, 10, 10), click = true, checked = on))
        screen.extra = wifi(true)
        val c = commands()
        runBlocking {
            c.run(listOf("tap", "text", "Wi-Fi"))
            screen.extra = wifi(false)
            assertTrue(c.run(listOf("undo")).text.contains("\"did\":\"turned it back on\""))
        }
        assertEquals(listOf("tap 2", "tap 2"), screen.done)
    }

    @Test fun undoPressesTheAppsOwnUndoFirst() {
        val c = commands()
        runBlocking {
            c.run(listOf("tap", "0"))
            screen.extra = listOf(ScreenNode("Button", "UNDO", "", "", listOf(0, 0, 10, 10), click = true))
            assertTrue(c.run(listOf("undo")).text.contains("the app's own undo"))
        }
        assertEquals(listOf("tap 0", "tap 2"), screen.done)
    }

    @Test fun undoSaysWhenSomethingCantBeTakenBack() {
        val c = commands()
        runBlocking {
            c.run(listOf("tap", "0"))
            val said = c.run(listOf("undo")).text
            assertTrue(said, said.startsWith("error: \"Send\" can't be taken back"))
        }
        assertEquals(listOf("tap 0"), screen.done)
    }

    @Test fun aPauseHoldsTheScreenUntilTheUserGoesOn() {
        var held = true
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = {
            clock += it
            if (clock > 10_000) held = false
        }, held = { held })
        assertTrue(runBlocking { c.run(listOf("tap", "0")) }.text.startsWith("ok"))
        assertEquals(listOf("tap 0"), screen.done)
        val stuck = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, held = { true })
        assertTrue(runBlocking { stuck.run(listOf("tap", "0")) }.text.startsWith("error: the user paused you"))
    }

    @Test fun eachActSaysWhatItsDoing() {
        val steps = ArrayList<ScreenStep>()
        val c = ScreenCommands(true, { screen }, { ScreenAnswer.Yes }, save = { p, _ -> p }, now = { clock }, sleep = { clock += it }, doing = { steps += it })
        runBlocking {
            c.run(listOf("open", "org.chat"))
            c.run(listOf("tap", "0"))
            c.run(listOf("type", "on my way"))
            c.run(listOf("tap", "50%", "50%"))
            c.run(listOf("dump"))
        }
        assertEquals(listOf(ScreenStep("open", "org.chat"), ScreenStep("tap", "Send"), ScreenStep("type", "on my way"), ScreenStep("tap", null)), steps)
    }
}
