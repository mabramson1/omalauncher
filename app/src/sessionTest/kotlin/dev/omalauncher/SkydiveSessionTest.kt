package dev.omalauncher

import android.Manifest
import android.app.Application
import android.os.Looper
import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.skydive.HandsTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowLog
import com.sun.net.httpserver.HttpServer
import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SkydiveSessionTest {
    class Talk(
        private val socket: Socket,
    ) {
        val got = CopyOnWriteArrayList<JSONObject>()
        @Volatile var ended = false
        @Volatile var dead = false

        fun texts() = got.mapNotNull { it.optJSONObject("realtimeInput")?.optString("text")?.takeIf(String::isNotEmpty) }
        fun sounds() = got.count { it.optJSONObject("realtimeInput")?.has("audio") == true }
        fun answers() = got.mapNotNull { it.optJSONObject("toolResponse")?.getJSONArray("functionResponses")?.getJSONObject(0) }

        fun raw(t: String) = frame(1, t.toByteArray())
        fun say(o: JSONObject) = frame(1, o.toString().toByteArray())
        fun ready() = say(JSONObject().put("setupComplete", JSONObject()))
        fun user(text: String) = say(JSONObject().put("serverContent", JSONObject().put("inputTranscription", JSONObject().put("text", text))))
        fun model(text: String) = say(JSONObject().put("serverContent", JSONObject().put("outputTranscription", JSONObject().put("text", text))))
        fun turnDone() = say(JSONObject().put("serverContent", JSONObject().put("turnComplete", true)))
        fun call(id: String, name: String, args: JSONObject = JSONObject()) = say(JSONObject().put("toolCall", JSONObject().put("functionCalls", JSONArray().put(JSONObject().put("id", id).put("name", name).put("args", args)))))
        fun handle(h: String) = say(JSONObject().put("sessionResumptionUpdate", JSONObject().put("newHandle", h).put("resumable", true)))
        fun goAway() = say(JSONObject().put("goAway", JSONObject()))
        fun close(code: Int, why: String) = frame(8, byteArrayOf((code shr 8).toByte(), code.toByte()) + why.toByteArray())
        fun drop() = socket.close()

        @Synchronized fun frame(op: Int, b: ByteArray) {
            val o = socket.getOutputStream()
            o.write(0x80 or op)
            if (b.size < 126) o.write(b.size) else { o.write(126); o.write(b.size shr 8); o.write(b.size and 255) }
            o.write(b)
            o.flush()
        }

        fun run() {
            val i = DataInputStream(socket.getInputStream())
            try {
                while (true) {
                    val op = i.readUnsignedByte() and 15
                    var n = (i.readUnsignedByte() and 127).toLong()
                    if (n == 126L) n = i.readUnsignedShort().toLong() else if (n == 127L) n = i.readLong()
                    val mask = ByteArray(4).also(i::readFully)
                    val b = ByteArray(n.toInt()).also(i::readFully)
                    for (k in b.indices) b[k] = (b[k].toInt() xor mask[k and 3].toInt()).toByte()
                    if (dead) continue
                    if (op == 1) got += JSONObject(String(b))
                    if (op == 9) frame(10, b)
                    if (op == 8) { runCatching { frame(8, b.copyOf(minOf(2, b.size))) }; break }
                }
            } catch (_: Exception) {
            }
            ended = true
            runCatching { socket.close() }
        }
    }

    private val asked = CopyOnWriteArrayList<JSONObject>()
    @Volatile private var thinks: (JSONObject) -> List<String> = { listOf("NO") }
    @Volatile private var thinksMs = 0L

    private val model =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = java.util.concurrent.Executors.newCachedThreadPool()
            createContext("/") { x ->
                if (x.requestMethod == "GET") {
                    x.sendResponseHeaders(200, 2)
                    x.responseBody.use { it.write("{}".toByteArray()) }
                } else {
                    val o = JSONObject(String(x.requestBody.readBytes())).also { asked += it }
                    Thread.sleep(thinksMs)
                    val out = thinks(o).joinToString("") { "data: " + JSONObject().put("delta", JSONObject().put("type", "text").put("text", it + "\n")) + "\n\n" }.toByteArray()
                    x.sendResponseHeaders(200, 0)
                    x.responseBody.use { it.write(out) }
                }
            }
            start()
        }

    private val server = ServerSocket(0)
    private val talks = CopyOnWriteArrayList<Talk>()
    @Volatile private var refuse = false
    private val handed = ArrayList<Skydive.HandOver>()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val phone = HandsTest.Phone()
    private var screen: ScreenControl? = phone
    @Volatile private var mics = 0
    @Volatile private var micBroken = 0
    private val threads = CopyOnWriteArrayList<Thread>()

    init {
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                if (refuse) { s.close(); continue }
                thread(isDaemon = true) {
                    val r = s.getInputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(r.read().toChar())
                    val key = Regex("Sec-WebSocket-Key: (.*)\r").find(head)!!.groupValues[1]
                    val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
                    s.getOutputStream().write("HTTP/1.1 101 x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
                    Talk(s).also { talks += it }.run()
                }
            }
        }
        ShadowAudioRecord.setSourceProvider {
            mics++
            object : ShadowAudioRecord.AudioRecordSource {
                override fun readInByteArray(audioData: ByteArray, offsetInBytes: Int, sizeInBytes: Int, isBlocking: Boolean): Int {
                    if (Thread.currentThread() !in threads) threads += Thread.currentThread()
                    if (micBroken > 0) { micBroken--; return -6 }
                    Thread.sleep(20)
                    return sizeInBytes
                }
            }
        }
    }

    @Volatile private var cards = false
    @Volatile private var card: CompletableDeferred<Boolean>? = null
    @Volatile private var agent = true
    private val told = ArrayList<Skydive.HandOver>()
    private val spoke = ArrayList<String>()
    @Volatile private var speaks = 0

    private val mouth =
        object : Skydive.Aloud {
            override val speaking get() = speaks > 0

            override fun say(text: String) {
                spoke += text
            }

            override fun hush() {
                speaks = 0
            }

            override fun inTalk(on: Boolean) = Unit
        }

    private class Asked(
        val goal: String,
        val did: List<String>,
        val bring: Boolean,
    )

    private val behind = ArrayList<Asked>()
    @Volatile private var behindStopped = 0

    private val hidden =
        object : Skydive.Behind {
            override fun begin(
                goal: String,
                lately: String,
                did: List<String>,
                bring: Boolean,
            ) = behind.add(Asked(goal, did, bring))

            override fun stop(): Boolean {
                behindStopped++
                return true
            }

            override fun show() = Unit
        }

    private fun hear(text: String) = Skydive::class.java.getDeclaredMethod("instant", String::class.java, Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(sky, text, android.os.SystemClock.uptimeMillis(), true)

    private fun prompt(o: JSONObject) = o.getJSONArray("input").getJSONObject(0).getString("text")

    @Volatile private var low = false

    private val sky: Skydive by lazy {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        val commands = ScreenCommands(true, { phone }, ScreenConsent { app ->
                    if (!cards || sky.mayUse(app.label)) {
                        ScreenAnswer.Yes
                    } else {
                        val reply = CompletableDeferred<Boolean>().also { card = it }
                        sky.askFor(app.label, { reply.complete(it) }) { if (reply.await()) ScreenAnswer.Yes else ScreenAnswer.No }
                    }
                }, save = { _, _ -> null }, swift = true, sleep = {})
        Skydive(app, scope, { commands }, oma = { agent }, handOver = { handed += it }, aloud = mouth, done = { told += it }, behind = { hidden }, lowEnergy = { low }, control = { screen }, key = { "k" }, url = { "ws://127.0.0.1:${server.localPort}/" }, web = { URI("http://127.0.0.1:${model.address.port}/").toURL().openConnection() as HttpURLConnection })
    }

    private fun wait(what: String, ms: Int = 20_000, until: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!until()) {
            if (System.currentTimeMillis() > end) throw AssertionError("never: $what; state ${sky.state}, error ${sky.error}, talks ${talks.size}, log:\n" + story() + "\n" + ShadowLog.getLogs().filter { it.tag == "skydive" || it.tag == "live-audio" }.takeLast(12).joinToString("\n") { it.msg + " " + (it.throwable ?: "") })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
    }

    private fun story(): String {
        val log = Skydive::class.java.getDeclaredField("log").apply { isAccessible = true }.get(sky)
        return log.javaClass.getMethod("text").invoke(log) as String
    }

    private fun pass(ms: Int) {
        val end = System.currentTimeMillis() + ms
        wait("time passes", ms + 5_000) { System.currentTimeMillis() > end }
    }

    private fun up(n: Int = 1): Talk {
        wait("connection $n") { talks.size >= n && talks[n - 1].got.isNotEmpty() }
        assertTrue(talks[n - 1].got[0].has("setup"))
        talks[n - 1].ready()
        wait("ready $n") { sky.state == Skydive.State.Listening }
        return talks[n - 1]
    }

    @Test fun aQuietTalkEndsAfterHalfAMinuteInLowEnergyMode() {
        low = true
        assertTrue(sky.start())
        up()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(35))
        wait("it ends by itself") { sky.state == Skydive.State.Off }
        assertEquals(app.getString(R.string.skydive_idle_low_energy), sky.error)
    }

    @Test fun aQuietTalkGoesOnForTwoMinutesOtherwise() {
        assertTrue(sky.start())
        up()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(35))
        pass(300)
        assertTrue(sky.state != Skydive.State.Off)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(100))
        wait("it ends by itself") { sky.state == Skydive.State.Off }
        assertEquals(app.getString(R.string.skydive_idle), sky.error)
    }

    @After fun end() {
        sky.stop()
        pass(100)
        server.close()
        model.stop(0)
    }

    @Test fun itConnectsListensAndActs() {
        assertTrue(sky.start())
        val t = up()
        wait("sound") { t.sounds() > 5 }
        wait("hello") { t.texts().isNotEmpty() }
        t.call("1", "tap", JSONObject().put("target", "Photos"))
        wait("answer") { t.answers().isNotEmpty() }
        assertEquals("1", t.answers()[0].getString("id"))
        assertTrue(phone.done.toString(), "tap 2" in phone.done)
    }

    @Test fun soundFromBeforeItWasReadyIsSentToo() {
        sky.start()
        wait("connection") { talks.size == 1 && talks[0].got.isNotEmpty() }
        pass(600)
        assertEquals(0, talks[0].sounds())
        talks[0].ready()
        wait("the early sound at once", 1_000) { talks[0].sounds() >= 15 }
    }

    @Test fun everyCallGetsAnAnswerEvenABrokenOne() {
        sky.start()
        val t = up()
        t.call("1", "nonsense")
        t.call("2", "steps", JSONObject().put("steps", "not a list"))
        t.call("3", "tap", JSONObject().put("target", JSONObject()))
        phone.onRead = { error("the screen broke") }
        t.call("4", "read_screen")
        t.call("5", "do_it", JSONObject())
        wait("five answers") { t.answers().size == 5 }
        assertEquals(listOf("1", "2", "3", "4", "5"), t.answers().map { it.getString("id") })
    }

    @Test fun stoppedWhileConnectingLeavesNothingBehind() {
        sky.start()
        sky.stop()
        pass(1500)
        assertTrue(talks.all { it.ended })
        assertEquals(Skydive.State.Off, sky.state)
        assertTrue(sky.start())
        val n = talks.size + 1
        wait("a new one") { talks.count { !it.ended && it.got.isNotEmpty() } == 1 }
        val t = talks.last()
        t.ready()
        wait("ready") { sky.state == Skydive.State.Listening }
        pass(800)
        assertEquals(1, talks.count { !it.ended })
        assertTrue(n >= 1)
    }

    @Test fun turnedOffAndOnQuicklyThereIsOneMicrophoneAndOneTalk() {
        repeat(4) {
            sky.start()
            pass(30)
            sky.stop()
        }
        sky.start()
        wait("a talk") { talks.isNotEmpty() && talks.last().got.isNotEmpty() && !talks.last().ended }
        pass(1200)
        val live = talks.filter { !it.ended }
        assertEquals(1, live.size)
        live[0].ready()
        wait("ready") { sky.state == Skydive.State.Listening }
        pass(300)
        val before = live[0].sounds()
        pass(1000)
        val rate = live[0].sounds() - before
        assertTrue("$rate pieces in a second", rate in 20..60)
    }

    @Test fun aDroppedConnectionIsPickedUpWithTheSameTalk() {
        sky.start()
        val t = up()
        t.handle("h1")
        pass(100)
        t.drop()
        val u = up(2)
        assertEquals("h1", u.got[0].getJSONObject("setup").getJSONObject("sessionResumption").getString("handle"))
        wait("sound again") { u.sounds() > 5 }
        assertTrue(handed.isEmpty())
    }

    @Test fun whenGeminiStaysAwayOmaGetsWhatWasAsked() {
        sky.start()
        val t = up()
        t.user("order me a large latte")
        pass(100)
        refuse = true
        t.drop()
        wait("it gives up", 30_000) { sky.state == Skydive.State.Off }
        assertEquals(listOf("order me a large latte"), handed.map { it.asked })
        assertTrue(handed[0].dropped)
    }

    @Test fun aUsedUpQuotaHandsOverAtOnce() {
        sky.start()
        val t = up()
        t.user("order me a large latte")
        pass(50)
        t.close(1011, "You exceeded your current quota")
        wait("it gives up", 3_000) { handed.size == 1 }
        assertEquals(Skydive.State.Off, sky.state)
    }

    @Test fun whatWasAnsweredIsntHandedOver() {
        sky.start()
        val t = up()
        t.user("order me a large latte")
        t.model("It's ordered.")
        t.turnDone()
        pass(100)
        t.close(1011, "You exceeded your current quota")
        wait("it gives up") { sky.state == Skydive.State.Off }
        assertTrue(handed.isEmpty())
    }

    @Test fun aServerThatNeverSaysReadyIsGivenUp() {
        sky.start()
        wait("connection") { talks.size == 1 }
        wait("it gives up", 40_000) { sky.state == Skydive.State.Off }
        pass(300)
        assertTrue(talks.all { it.ended })
        assertNotNull(sky.error)
    }

    @Test fun oneThatKeepsFallingOverIsGivenUp() {
        sky.start()
        var n = 1
        wait("it gives up", 60_000) {
            if (talks.size >= n && talks[n - 1].got.isNotEmpty()) {
                talks[n - 1].ready()
                Thread.sleep(20)
                talks[n - 1].close(1011, "internal error")
                n++
            }
            sky.state == Skydive.State.Off
        }
        assertTrue("$n", n in 4..8)
    }

    @Test fun askingForOmaPassesItOnAndEnds() {
        sky.start()
        val t = up()
        t.user("ask Oma to research espresso grinders")
        wait("handed over") { handed.size == 1 }
        assertEquals("research espresso grinders", handed[0].asked)
        assertFalse(handed[0].dropped)
        assertEquals(Skydive.State.Off, sky.state)
        wait("closed") { t.ended }
    }

    @Test fun geminiCanPassItOnToo() {
        sky.start()
        val t = up()
        t.user("compare these two phones in depth")
        t.call("1", "ask_oma", JSONObject().put("request", "Compare the S24 Ultra and the Pixel 10 in depth"))
        wait("handed over") { handed.size == 1 }
        assertEquals("Compare the S24 Ultra and the Pixel 10 in depth", handed[0].asked)
        assertTrue(handed[0].talk, "compare these two phones" in handed[0].talk)
    }

    @Test fun afterStopNothingIsDoneUntilTheUserAsks() {
        sky.start()
        val t = up()
        t.user("Stop.")
        pass(600)
        t.call("1", "tap", JSONObject().put("target", "Photos"))
        wait("an answer") { t.answers().size == 1 }
        assertTrue(phone.done.isEmpty())
        t.user("tap photos for me now")
        pass(100)
        t.call("2", "tap", JSONObject().put("target", "Photos"))
        wait("it's done") { phone.done.isNotEmpty() }
    }

    private fun tap(what: String, confirmed: Boolean = false) = JSONObject().put("target", what).put("confirmed", confirmed)

    private fun sent() = phone.done.count { it == "tap 1" }

    @Test fun aYesToThePhonesQuestionDoesItAtOnceAndOnlyOnce() {
        sky.start()
        val t = up()
        t.user("tell Dana I'm late")
        t.call("1", "tap", tap("Send"))
        wait("the question") { t.answers().any { it.getJSONObject("response").has("needs_confirmation") } }
        assertEquals(0, sent())
        t.model("Should I send it?")
        t.turnDone()
        pass(100)
        t.user("Yes.")
        wait("it's sent without Gemini calling again", 3_000) { sent() == 1 }
        t.call("2", "tap", tap("Send", confirmed = true))
        wait("the answer") { t.answers().size == 2 }
        pass(300)
        assertEquals(1, sent())
        t.call("3", "tap", tap("Send"))
        pass(400)
        assertEquals(1, sent())
    }

    @Test fun aYesToGeminisOwnQuestionIsEnough() {
        sky.start()
        val t = up()
        t.user("tell Dana I'm late")
        t.model("Okay, it says I'm late. Should I send it?")
        t.turnDone()
        pass(100)
        t.user("yeah go ahead and stop asking")
        pass(700)
        t.call("1", "tap", tap("Send"))
        wait("sent", 2_000) { sent() == 1 }
        wait("the answer") { t.answers().isNotEmpty() }
        assertFalse(t.answers()[0].getJSONObject("response").has("needs_confirmation"))
    }

    @Test fun oneYesIsEnoughForTheWholeTask() {
        sky.start()
        val t = up()
        t.user("tell Dana and Sam I'm late")
        t.call("1", "tap", tap("Send"))
        wait("the question") { t.answers().size == 1 }
        t.model("Send it?")
        t.turnDone()
        pass(100)
        t.user("yes")
        wait("the first") { sent() == 1 }
        pass(6_500)
        phone.nodes = listOf(phone.nodes[0], phone.nodes[1].copy(text = "Send message"), phone.nodes[2])
        t.call("2", "tap", tap("Send message"))
        wait("the second") { t.answers().size == 2 }
        assertEquals(2, sent())
        pass(2_800)
        t.user("now text my boss that I quit")
        pass(3_000)
        t.call("3", "tap", tap("Send message"))
        wait("a new question") { t.answers().size == 3 }
        assertTrue(story(), t.answers()[2].getJSONObject("response").has("needs_confirmation"))
        assertEquals(2, sent())
    }

    @Test fun aNoIsANo() {
        sky.start()
        val t = up()
        t.user("tell Dana I'm late")
        t.call("1", "tap", tap("Send"))
        wait("the question") { t.answers().size == 1 }
        t.model("Should I send it?")
        t.turnDone()
        pass(100)
        t.user("no, don't send it")
        pass(1_500)
        assertEquals(0, sent())
    }

    @Test fun aSpokenYesAnswersTheCardForAnApp() {
        cards = true
        sky.start()
        val t = up()
        t.user("look at my pictures")
        pass(500)
        t.call("1", "tap", tap("Photos"))
        wait("the card") { card != null }
        assertTrue(phone.done.isEmpty())
        pass(800)
        t.user("yes")
        wait("done", 3_000) { "tap 2" in phone.done }
        card = null
        t.call("2", "tap", tap("Photos"))
        wait("no second card") { t.answers().size == 2 }
        assertEquals(null, card)
    }

    @Test fun anAppTheUserNamedNeedsNoCard() {
        cards = true
        sky.start()
        val t = up()
        t.user("open Chat and look at my photos")
        pass(500)
        t.call("1", "tap", tap("Photos"))
        wait("done", 3_000) { "tap 2" in phone.done }
        assertEquals(null, card)
    }

    @Test fun theFastHandsStartOnTheUsersWordsAndAskOnce() {
        thinks = { o ->
            val text = o.getJSONArray("input").getJSONObject(0).getString("text")
            if ("1. " !in text) listOf("tap Photos", "tap Send") else listOf("DONE sent it")
        }
        thinksMs = 120
        sky.start()
        val t = up()
        t.user("share my newest photo with Dana")
        wait("the first tap", 2_500) { "tap 2" in phone.done }
        wait("the question", 2_000) { sky.review == "Send" }
        assertEquals(0, sent())
        t.model("Should I send it?")
        t.turnDone()
        pass(800)
        t.user("yes")
        wait("it goes on", 2_000) { sent() == 1 }
        wait("Gemini hears of it", 6_000) { t.texts().any { "done with" in it } }
        assertEquals(1, sent())
    }

    @Test fun askingForTheSameThingDoesntStartItOver() {
        thinks = { o -> if ("1. " !in o.getJSONArray("input").getJSONObject(0).getString("text")) listOf("tap Photos") else listOf("DONE they're open") }
        thinksMs = 900
        sky.start()
        val t = up()
        t.user("show me my newest photos")
        pass(700)
        t.call("1", "do_it", JSONObject().put("goal", "Show the newest photos"))
        wait("the tap", 1_800) { "tap 2" in phone.done }
        assertEquals(1, asked.count { "1. " !in prompt(it) })
        wait("an answer") { t.answers().isNotEmpty() }
        assertTrue(t.answers()[0].toString(), "already on it" in t.answers()[0].getJSONObject("response").getString("result"))
    }

    @Test fun sayingSomethingElseInsteadOfAnsweringTheCardFreesThePhone() {
        cards = true
        thinks = { listOf("tap Photos") }
        sky.start()
        val t = up()
        t.user("look at my newest pictures")
        wait("the card") { card != null }
        pass(1_000)
        t.user("play some music instead of that please")
        pass(900)
        t.call("1", "read_screen")
        wait("the phone answers", 1_500) { t.answers().size == 1 }
        assertTrue(phone.done.isEmpty())
    }

    @Test fun aPlainQuestionStartsNothingOnTheScreen() {
        thinks = { listOf("tap Photos") }
        sky.start()
        val t = up()
        t.user("what's the capital of France?")
        pass(1_500)
        assertTrue(asked.isEmpty())
        assertTrue(phone.done.isEmpty())
    }

    @Test fun whatGoogleCountsIsWhatIsShown() {
        sky.start()
        val t = up()
        val before = sky.usage.dollars
        repeat(3) {
            t.say(JSONObject("""{"serverContent":{"turnComplete":true},"usageMetadata":{"promptTokenCount":10000,"responseTokenCount":100,"promptTokensDetails":[{"modality":"VIDEO","tokenCount":10000}],"responseTokensDetails":[{"modality":"AUDIO","tokenCount":100}]}}"""))
        }
        pass(300)
        assertEquals(0.0336, sky.spentNow, 0.0001)
        sky.stop()
        assertEquals(before + 0.0336, sky.usage.dollars, 0.0001)
    }

    @Test fun theMonthlyLimitEndsItAndKeepsItOff() {
        sky.limitTo(5)
        sky.start()
        val t = up()
        t.say(JSONObject("""{"serverContent":{"turnComplete":true},"usageMetadata":{"promptTokenCount":7000000}}"""))
        wait("it stops by itself", 45_000) { sky.state == Skydive.State.Off }
        assertTrue(sky.error!!, "limit" in sky.error!!)
        assertFalse(sky.start())
        sky.limitTo(0)
        assertTrue(sky.start())
    }

    @Test fun aScreenThatDoesntChangeIsSentOnce() {
        fun screen(level: Int) = Pixels(120, 240, IntArray(120 * 240) { level * 0x010101 })
        phone.picture = screen(40)
        sky.start()
        val t = up()
        fun frames() = t.got.count { it.optJSONObject("realtimeInput")?.has("video") == true }
        wait("the first") { frames() == 1 }
        pass(5_000)
        assertEquals(1, frames())
        phone.picture = screen(200)
        wait("the change", 4_000) { frames() == 2 }
    }

    @Test fun quickModeDoesItWithoutALiveTalkAndEndsByItself() {
        thinks = { o -> if ("1. " !in prompt(o)) listOf("tap Photos") else listOf("DONE Your photos are open.") }
        assertTrue(sky.quickly("show me my newest photos"))
        wait("the tap", 1_500) { "tap 2" in phone.done }
        wait("it says so", 1_500) { spoke == listOf("Your photos are open.") }
        assertTrue(sky.state != Skydive.State.Off)
        wait("it ends", 9_000) { sky.state == Skydive.State.Off }
        assertTrue(talks.isEmpty())
        assertTrue(handed.isEmpty())
        assertEquals(listOf("show me my newest photos"), told.map { it.asked })
        assertEquals(listOf("tap Photos"), told[0].did)
    }

    @Test fun whatWasPlannedDuringTheLastPauseIsUsedAtOnce() {
        thinksMs = 700
        thinks = { listOf("tap Photos", "EXPECT \"Your photos\" Your photos are open.") }
        phone.after = { nodes = listOf(ScreenNode("TextView", "Your photos", "", "", listOf(0, 0, 900, 100))) }
        sky.foresee("show me my newest photos")
        wait("the plan") { asked.size == 1 }
        pass(900)
        assertTrue(phone.done.isEmpty())
        assertEquals(Skydive.State.Off, sky.state)
        val began = System.currentTimeMillis()
        assertTrue(sky.quickly("Show me my newest photos."))
        wait("it says so", 2_000) { spoke == listOf("Your photos are open.") }
        assertTrue("${System.currentTimeMillis() - began} ms", System.currentTimeMillis() - began < 700)
        assertEquals(listOf("tap 2"), phone.done)
        assertEquals(1, asked.size)
        assertTrue(story(), "planned while the user was still talking" in story())
    }

    @Test fun aPlanForHalfASentenceIsDropped() {
        thinks = { o -> if ("album" in prompt(o)) listOf("tap Send") else listOf("DONE your photos") }
        phone.nodes = listOf(ScreenNode("Button", "Photos", "", "", listOf(0, 0, 200, 200), click = true))
        sky.foresee("show me the album photos")
        wait("the plan") { asked.size == 1 }
        sky.quickly("open the pictures I took today")
        wait("it says so", 2_000) { spoke.isNotEmpty() }
        assertEquals(listOf("your photos"), spoke)
        assertEquals(2, asked.size)
        assertTrue(phone.done.isEmpty())
    }

    @Test fun nothingIsPlannedForWhatIsntForThePhoneOrJustACommand() {
        for (said in listOf("go back", "stop", "photos", "what's the capital of France", "turn the volume up")) sky.foresee(said)
        pass(400)
        assertTrue(asked.map(::prompt).toString(), asked.isEmpty())
    }

    @Test fun itAsksAboutTheMessageItselfAndWhoGetsIt() {
        phone.nodes = listOf(
            ScreenNode("TextView", "Dana", "", "", listOf(100, 60, 400, 120)),
            ScreenNode("EditText", "Running late, call you soon", "", "", listOf(0, 1800, 800, 1900), edit = true, focused = true, label = "Message"),
            ScreenNode("Button", "Send", "", "", listOf(800, 1800, 1000, 1900), click = true),
        )
        phone.after = { nodes = listOf(ScreenNode("TextView", "Running late, call you soon", "", "", listOf(100, 900, 900, 960))) }
        thinks = { listOf("tap Send", "EXPECT \"Running late, call you soon\" Sent.") }
        sky.quickly("tell Dana I'm running late")
        wait("the question", 2_000) { spoke.lastOrNull() == "Send “Running late, call you soon” to Dana?" }
        assertEquals("Send “Running late, call you soon” to Dana", sky.reviewAbout)
        assertFalse(story(), "Running late" in story())
        assertTrue(phone.done.isEmpty())
        pass(1_300)
        hear("yes")
        wait("said", 2_500) { spoke.last() == "Sent." }
        assertEquals(listOf("tap 2"), phone.done)
        val approvals = Skydive::class.java.getDeclaredField("approvals").apply { isAccessible = true }.get(sky) as dev.omalauncher.skydive.Approvals
        assertTrue(approvals.covers("Send"))
        assertFalse(approvals.covers("Call"))
    }

    @Test fun quickModeAsksOnceOutLoudAndASpokenYesSendsIt() {
        thinks = { o -> if ("1. " !in prompt(o)) listOf("tap Send") else listOf("DONE Sent.") }
        sky.quickly("tell Dana I'm late")
        wait("the question", 2_000) { spoke.lastOrNull() == "Shall I press Send?" }
        pass(900)
        assertEquals(0, sent())
        hear("yes")
        wait("sent", 1_500) { sent() == 1 }
        wait("said", 1_500) { spoke.last() == "Sent." }
        assertEquals(2, spoke.size)
    }

    @Test fun aNoInQuickModeSendsNothing() {
        thinks = { listOf("tap Send") }
        sky.quickly("tell Dana I'm late")
        wait("the question", 2_000) { sky.review == "Send" }
        pass(900)
        hear("no don't send it")
        wait("okay", 1_500) { spoke.last() == "Okay, I won't." }
        pass(500)
        assertEquals(0, sent())
        assertTrue(handed.isEmpty())
    }

    @Test fun itsOwnQuestionHeardThroughTheSpeakerIsNoAnswer() {
        thinks = { listOf("tap Send") }
        sky.quickly("tell Dana I'm late")
        wait("the question", 2_000) { sky.review == "Send" }
        speaks = 1
        pass(300)
        hear("yes")
        hear("shall I press send")
        speaks = 0
        pass(50)
        hear("yes")
        pass(500)
        hear("shall I press send")
        pass(300)
        assertEquals(0, sent())
        assertEquals("Send", sky.review)
        pass(1_000)
        hear("yes")
        wait("sent", 1_500) { sent() == 1 }
    }

    @Test fun quickModeAsksWhatItNeedsToKnowAndGoesOnWithTheAnswer() {
        thinks = { o ->
            when {
                "The user answered" !in prompt(o) -> listOf("ASK What should it say?")
                "1. " !in prompt(o) -> listOf("tap Photos")
                else -> listOf("DONE Okay.")
            }
        }
        sky.quickly("text Dana")
        wait("the question", 2_000) { spoke.lastOrNull() == "What should it say?" }
        pass(10_000)
        assertTrue(sky.state != Skydive.State.Off)
        hear("late")
        wait("it goes on", 1_500) { "tap 2" in phone.done }
        assertTrue("The user answered: \"late\"" in prompt(asked[1]))
        assertTrue("text Dana" in prompt(asked[1]))
    }

    @Test fun aCorrectionWhileItWorksChangesWhatItDoes() {
        thinks = { o -> if ("Heard since" in prompt(o)) listOf("DONE The other one it is.") else listOf("tap Photos", "wait \"Never there\"") }
        thinksMs = 300
        sky.quickly("open the first album")
        wait("a step", 2_000) { "tap 2" in phone.done }
        pass(150)
        hear("no I meant the second album")
        wait("it changed", 3_000) { spoke.lastOrNull() == "The other one it is." }
        assertTrue("1. tap Photos" in prompt(asked.last()))
    }

    @Test fun stopEndsQuickModeAtOnce() {
        thinks = { listOf("tap Photos", "wait \"Never there\"") }
        sky.quickly("open the first album")
        wait("a step", 2_000) { phone.done.isNotEmpty() }
        hear("stop")
        assertEquals(Skydive.State.Off, sky.state)
        val before = asked.size
        pass(700)
        assertEquals(before, asked.size)
        assertTrue(handed.isEmpty())
    }

    @Test fun whatIsntForThePhoneGoesToOma() {
        thinks = { listOf("NO") }
        sky.quickly("write a poem about my app")
        wait("handed over", 2_500) { handed.size == 1 }
        assertEquals("write a poem about my app", handed[0].asked)
        assertFalse(handed[0].dropped)
        assertEquals(Skydive.State.Off, sky.state)
    }

    @Test fun strayWordsAfterwardsAreLeftAlone() {
        thinks = { o -> if ("photos" !in prompt(o).substringBefore("\n\n")) listOf("NO") else if ("1. " !in prompt(o)) listOf("tap Photos") else listOf("DONE There.") }
        sky.quickly("show me my newest photos")
        wait("done", 2_500) { spoke.isNotEmpty() }
        pass(1_500)
        hear("and then he said that we should leave")
        wait("it ends", 9_000) { sky.state == Skydive.State.Off }
        assertTrue(handed.isEmpty())
        assertEquals(1, spoke.size)
    }

    @Test fun whenItGetsStuckOmaTakesOverWithWhatWasDone() {
        thinks = { o -> if ("1. " !in prompt(o)) listOf("tap Photos") else listOf("STUCK there's no such album") }
        sky.quickly("open the holiday album")
        wait("handed over", 10_000) { handed.size == 1 }
        assertEquals(listOf("tap Photos"), handed[0].did)
    }

    @Test fun withoutAnAgentALiveTalkTakesOver() {
        agent = false
        thinks = { listOf("NO") }
        sky.quickly("write a poem about my app")
        val t = up()
        wait("the words", 2_000) { t.texts().any { "poem" in it } }
        assertFalse(sky.alone)
    }

    @Test fun heySkydiveOpensTheLiveTalkFromQuickMode() {
        thinks = { listOf("wait \"Never there\"") }
        sky.quickly("open the first album")
        pass(300)
        hear("hey skydive open my photos")
        val t = up()
        wait("the words", 2_000) { t.texts().any { "open my photos" in it } }
    }

    @Test fun aSpokenYesAnswersTheCardForAnAppInQuickModeToo() {
        cards = true
        thinks = { o -> if ("1. " !in prompt(o)) listOf("tap Photos") else listOf("DONE There.") }
        sky.quickly("look at my newest pictures")
        wait("the question", 2_500) { spoke.lastOrNull() == "May I use Chat?" }
        pass(900)
        hear("sure")
        wait("the tap", 2_000) { "tap 2" in phone.done }
    }

    @Test fun losingScreenAccessDoesntBreakTheTalk() {
        sky.start()
        val t = up()
        screen = null
        t.call("1", "read_screen")
        wait("an answer") { t.answers().size == 1 }
        pass(1500)
        assertEquals(Skydive.State.Listening, sky.state)
    }

    @Test fun aNetworkThatDiedSilentlyIsNoticed() {
        sky.start()
        val t = up()
        t.handle("h1")
        pass(50)
        t.dead = true
        wait("a second connection", 14_000) { talks.size == 2 }
        up(2)
        assertEquals(Skydive.State.Listening, sky.state)
    }

    @Test fun aMicrophoneThatStumblesIsOpenedAgain() {
        sky.start()
        val t = up()
        wait("sound") { t.sounds() > 3 }
        micBroken = 2
        wait("the errors") { micBroken == 0 }
        val n = t.sounds()
        wait("sound again") { t.sounds() > n + 5 }
        assertEquals(Skydive.State.Listening, sky.state)
    }

    @Test fun aMicrophoneThatsGoneHandsOver() {
        sky.start()
        val t = up()
        t.user("order me a large latte")
        pass(100)
        micBroken = Int.MAX_VALUE
        wait("it gives up", 15_000) { sky.state == Skydive.State.Off }
        assertEquals(1, handed.size)
    }

    @Test fun nonsenseFromTheServerChangesNothing() {
        sky.start()
        val t = up()
        for (m in listOf("", "null", "[]", "{", "{\"toolCall\":5}", "{\"toolCall\":{\"functionCalls\":[null,7,{}]}}", "{\"serverContent\":\"x\"}", "{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm\",\"data\":\"***\"}}]}}}", "{\"toolCallCancellation\":{\"ids\":[null]}}", "{\"sessionResumptionUpdate\":[]}", "{\"goAway\":null}")) t.raw(m)
        t.call("9", "read_screen")
        wait("an answer") { t.answers().any { it.getString("id") == "9" } }
        assertEquals(1, talks.size)
    }

    @Test fun stoppedInTheMiddleOfAMoveNothingMoreHappens() {
        sky.start()
        val t = up()
        phone.slow = 0
        t.call("1", "steps", JSONObject().put("steps", JSONArray(List(40) { "tap Photos" })))
        wait("it began") { phone.done.isNotEmpty() }
        sky.stop()
        pass(150)
        val n = phone.done.size
        pass(1500)
        assertEquals(n, phone.done.size)
        sky.start()
        val u = up(2)
        u.call("2", "tap", JSONObject().put("target", "Photos"))
        wait("the new talk works") { u.answers().isNotEmpty() }
        assertEquals("2", u.answers()[0].getString("id"))
    }

    @Test fun manyCallsAtOnceAreAllAnsweredOnce() {
        sky.start()
        val t = up()
        repeat(60) { t.call("c$it", if (it % 3 == 0) "read_screen" else "tap", JSONObject().put("target", "Photos")) }
        wait("all answers", 40_000) { t.answers().size >= 60 }
        pass(300)
        assertEquals(60, t.answers().map { it.getString("id") }.distinct().size)
        assertEquals(60, t.answers().size)
    }

    @Test fun theScreenGoingOffPausesItAndTheNextTalkHearsAtOnce() {
        val power = shadowOf(app.getSystemService(android.os.PowerManager::class.java))
        sky.start()
        val t = up()
        wait("sound") { t.sounds() > 3 }
        power.turnScreenOn(false)
        wait("paused", 5_000) { t.got.any { it.optJSONObject("realtimeInput")?.has("audioStreamEnd") == true } }
        pass(100)
        val n = t.sounds()
        pass(800)
        assertTrue(t.sounds() - n < 3)
        sky.stop()
        power.turnScreenOn(true)
        sky.start()
        wait("connection") { talks.size == 2 && talks[1].got.isNotEmpty() }
        pass(500)
        talks[1].ready()
        wait("the early sound", 1_000) { talks[1].sounds() >= 12 }
    }

    @Test fun randomTroubleNeverLeavesItBroken() {
        for (seed in 1..SEEDS) {
            val rnd = kotlin.random.Random(seed)
            val trace = StringBuilder("seed $seed:")
            try {
                repeat(40) {
                    val t = talks.lastOrNull { !it.ended && it.got.isNotEmpty() }
                    val what = rnd.nextInt(16)
                    trace.append(' ').append(what)
                    runCatching {
                        when (what) {
                            0, 1 -> sky.start()
                            2 -> sky.stop()
                            3, 4 -> t?.ready()
                            5 -> t?.drop()
                            6 -> t?.close(1011, listOf("internal error", "invalid handle", "quota exceeded", "going away").random(rnd))
                            7 -> t?.goAway()
                            8 -> t?.handle("h$it")
                            9 -> t?.user(listOf("order me a latte", "stop", "hey oma", "scroll down", "ask Oma to do it", "go back").random(rnd))
                            10 -> t?.call("s$seed-$it", listOf("tap", "steps", "read_screen", "scroll", "nonsense").random(rnd), JSONObject().put("target", "Photos").put("steps", JSONArray(listOf("tap Photos", "back"))))
                            11 -> t?.model("okay")
                            12 -> t?.turnDone()
                            13 -> sky.touched()
                            14 -> sky.tell("open Chat")
                            15 -> sky.start("go on")
                        }
                    }.onFailure { if (it !is java.io.IOException) throw it }
                    pass(rnd.nextInt(5, 120))
                }
                sky.stop()
                wait("everything closed, $trace", 12_000) { talks.all { it.ended } && threads.none { it.isAlive } }
                val n = talks.size
                assertTrue(trace.toString(), sky.start())
                wait("a new talk, $trace") { talks.drop(n).any { !it.ended && it.got.isNotEmpty() } }
                val u = talks.drop(n).first { !it.ended && it.got.isNotEmpty() }
                u.ready()
                wait("ready") { sky.state == Skydive.State.Listening }
                u.call("last-$seed", "read_screen")
                wait("it works after all that, $trace") { u.answers().any { it.getString("id") == "last-$seed" } }
                sky.stop()
                pass(200)
                val bad = ShadowLog.getLogs().filter { it.tag == "skydive" && ("something in skydive" in it.msg || "couldn't" in it.msg) }
                assertEquals("$trace", emptyList<String>(), bad.map { "${it.msg} ${it.throwable}" })
            } catch (e: Throwable) {
                throw AssertionError("$trace", e)
            }
        }
    }

    private companion object {
        const val SEEDS = 12
    }

    @Test fun whatsForTheBackgroundLeavesTheScreenAlone() {
        sky.start()
        val t = up()
        hear("find the cheapest flight to Miami in the background")
        wait("it went to the background") { behind.isNotEmpty() }
        assertEquals("find the cheapest flight to Miami", behind[0].goal)
        assertFalse(behind[0].bring)
        pass(400)
        assertTrue(asked.isEmpty())
        assertTrue(phone.done.isEmpty())
        t.call("a", "do_it", JSONObject().put("goal", "find the cheapest flight to Miami").put("background", true))
        wait("an answer") { t.answers().isNotEmpty() }
        assertEquals(1, behind.size)
        hear("stop the background task")
        assertEquals(1, behindStopped)
        assertEquals(Skydive.State.Listening, sky.state)
    }

    @Test fun geminiCanSendSomethingToTheBackground() {
        sky.start()
        val t = up()
        t.call("a", "do_it", JSONObject().put("goal", "check the order in Amazon").put("background", true))
        wait("an answer") { t.answers().isNotEmpty() }
        assertEquals("check the order in Amazon", behind.single().goal)
        assertTrue("hidden background screen" in t.answers()[0].toString())
        assertTrue(asked.isEmpty())
        assertTrue("background" in t.got[0].toString())
    }

    @Test fun whatIsGoingOnMovesToTheBackground() {
        thinksMs = 1_500
        thinks = { listOf("tap Photos", "tap Photos") }
        sky.start()
        val t = up()
        t.call("a", "do_it", JSONObject().put("goal", "clean up my photos"))
        wait("the hands are on it") { asked.isNotEmpty() }
        hear("do this in the background")
        wait("it moved") { behind.isNotEmpty() }
        assertEquals("clean up my photos", behind[0].goal)
        assertTrue(behind[0].bring)
    }

    @Test fun quickModeSaysItsOnIt() {
        assertTrue(sky.quickly("check my Amazon order in the background"))
        wait("it went to the background") { behind.isNotEmpty() }
        assertEquals("check my Amazon order", behind[0].goal)
        assertTrue(spoke.toString(), spoke.any { "background" in it })
        assertTrue(asked.isEmpty())
    }
}
