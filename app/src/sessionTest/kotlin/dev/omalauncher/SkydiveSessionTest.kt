package dev.omalauncher

import android.Manifest
import android.app.Application
import android.os.Looper
import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.skydive.HandsTest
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
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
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

    private val sky: Skydive by lazy {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val commands = ScreenCommands(true, { phone }, ScreenConsent { ScreenAnswer.Yes }, save = { _, _ -> null }, swift = true, sleep = {})
        Skydive(app, scope, { commands }, oma = { true }, handOver = { handed += it }, control = { screen }, key = { "k" }, url = { "ws://127.0.0.1:${server.localPort}/" })
    }

    private fun wait(what: String, ms: Int = 20_000, until: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!until()) {
            if (System.currentTimeMillis() > end) throw AssertionError("never: $what; state ${sky.state}, error ${sky.error}, talks ${talks.size}, log:\n" + ShadowLog.getLogs().filter { it.tag == "skydive" || it.tag == "live-audio" }.takeLast(12).joinToString("\n") { it.msg + " " + (it.throwable ?: "") })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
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

    @After fun end() {
        sky.stop()
        pass(100)
        server.close()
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
}
