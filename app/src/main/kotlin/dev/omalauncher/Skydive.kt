package dev.omalauncher

import android.content.Context
import android.graphics.Rect
import android.util.Base64
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.WorkerThread
import dev.omalauncher.net.openHttp
import java.util.Locale
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.gameCommand
import dev.omalauncher.linux.splitStep
import dev.omalauncher.net.WebSocket
import dev.omalauncher.voice.LiveAudio
import dev.omalauncher.voice.LiveEvent
import dev.omalauncher.voice.LiveProtocol
import dev.omalauncher.widgets.runtime.SecretBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException

class Skydive(
    private val context: Context,
    private val scope: CoroutineScope,
    private val commands: () -> ScreenCommands,
    private val notesOf: (String) -> List<String> = { emptyList() },
    private val taskNames: () -> List<String> = { emptyList() },
    private val idleStop: () -> Boolean = { true },
    private val gameMode: () -> Boolean = { true },
) {
    data class Usage(
        val month: String,
        val listenedMs: Long,
        val frames: Long,
        val spokeMs: Long,
    ) {
        val dollars get() = LiveProtocol.cost(listenedMs, frames, spokeMs)
    }

    enum class State { Off, Connecting, Listening, Speaking, Acting }

    var state by mutableStateOf(State.Off)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    val lines = mutableStateListOf<Pair<Boolean, String>>()

    var review by mutableStateOf<String?>(null)
        private set

    private var reviewed: CompletableDeferred<Boolean>? = null

    private val prefs = context.getSharedPreferences("skydive", Context.MODE_PRIVATE)

    var hasKey by mutableStateOf(prefs.contains(KEY))
        private set

    var keyCheck by mutableStateOf<Pair<Boolean, String>?>(null)
        private set

    var checking by mutableStateOf(false)
        private set

    var usage by mutableStateOf(readUsage())
        private set

    var slid by mutableStateOf(prefs.getBoolean(SLID, false))
        private set

    fun noteSlid() {
        if (slid) return
        slid = true
        prefs.edit().putBoolean(SLID, true).apply()
    }

    private val spokeBytes = java.util.concurrent.atomic.AtomicLong()

    private var listenedMs = 0L

    private var framesSent = 0L

    private var inGame = false

    private val audio = LiveAudio(context)

    @Volatile private var socket: WebSocket? = null

    @Volatile private var setUp = false

    private var handle: String? = null

    private var model = LiveProtocol.MODEL

    private var resume = false

    private var frames: Job? = null

    private var listening = false

    private var connected = false

    private var retries = 0

    private var greeted = false

    private val heard = StringBuilder()

    private val calls = HashMap<String, Job>()

    private var lastLook: IntArray? = null

    private var lastFrameAt = 0L

    var startedAt by mutableStateOf(0L)
        private set

    @Volatile private var paused = false

    private var lastActive = 0L

    private var frontApp: String? = null

    private var useToken = true

    private var plainSpeech = false

    var voice by mutableStateOf(prefs.getString(VOICE, null))
        private set

    var matchLanguage by mutableStateOf(prefs.getBoolean(LANGUAGE, true))
        private set

    fun useVoice(name: String?) {
        voice = name
        prefs.edit().apply { if (name == null) remove(VOICE) else putString(VOICE, name) }.apply()
    }

    fun useLanguage(on: Boolean) {
        matchLanguage = on
        prefs.edit().putBoolean(LANGUAGE, on).apply()
    }

    fun saveKey(key: String) {
        val clean = key.trim()
        if (clean.isEmpty()) return
        val sealed = SecretBox.seal(clean.toByteArray()) ?: return
        prefs.edit().putString(KEY, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
        hasKey = true
    }

    fun forgetKey() {
        prefs.edit().remove(KEY).apply()
        hasKey = false
        keyCheck = null
    }

    @MainThread
    fun checkKey() {
        val key = key() ?: return
        checking = true
        keyCheck = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { listOf(LiveProtocol.MODEL, LiveProtocol.FALLBACK_MODEL).firstNotNullOfOrNull { m -> probe(key, m).takeIf { it.first || m == LiveProtocol.FALLBACK_MODEL || it.second != NOT_FOUND } } }
            keyCheck =
                when {
                    result == null -> false to context.getString(R.string.skydive_key_unreachable, "")
                    result.first -> true to context.getString(R.string.skydive_key_ok, result.second)
                    result.second.startsWith(UNREACHABLE) -> false to context.getString(R.string.skydive_key_unreachable, result.second.removePrefix(UNREACHABLE))
                    else -> false to context.getString(R.string.skydive_key_bad, result.second)
                }
            checking = false
        }
    }

    @WorkerThread
    private fun probe(
        key: String,
        model: String,
    ): Pair<Boolean, String> =
        try {
            val c = openHttp(LiveProtocol.MODELS + model)
            try {
                c.setRequestProperty("x-goog-api-key", key)
                val code = c.responseCode
                if (code == 200) {
                    true to model
                } else {
                    val body = (c.errorStream ?: c.inputStream)?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
                    false to if (code == 404) NOT_FOUND else (LiveProtocol.errorOf(body) ?: "HTTP $code")
                }
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            false to UNREACHABLE + (e.message ?: e.javaClass.simpleName)
        }

    private fun month() = java.time.YearMonth.now().toString()

    private fun readUsage(): Usage {
        val m = month()
        return Usage(m, prefs.getLong("listened-$m", 0), prefs.getLong("frames-$m", 0), prefs.getLong("spoke-$m", 0))
    }

    @MainThread
    private fun saveUsage() {
        val spoke = spokeBytes.getAndSet(0) * 1000 / (LiveProtocol.OUT_RATE * 2)
        if (listenedMs == 0L && framesSent == 0L && spoke == 0L) return
        val now = readUsage()
        prefs.edit()
            .putLong("listened-${now.month}", now.listenedMs + listenedMs)
            .putLong("frames-${now.month}", now.frames + framesSent)
            .putLong("spoke-${now.month}", now.spokeMs + spoke)
            .apply()
        listenedMs = 0
        framesSent = 0
        usage = readUsage()
    }

    private fun key(): String? =
        prefs.getString(KEY, null)?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }?.let(SecretBox::unseal)?.toString(Charsets.UTF_8)

    @MainThread
    fun start(): Boolean {
        if (state != State.Off) return true
        error = null
        val key = key() ?: return fail(context.getString(R.string.skydive_no_key))
        if (ScreenAgent.control == null) return fail(context.getString(R.string.skydive_no_screen))
        if (!audio.allowed) return fail(context.getString(R.string.skydive_no_mic))
        lines.clear()
        heard.clear()
        connected = false
        handle = null
        model = LiveProtocol.MODEL
        state = State.Connecting
        retries = 0
        greeted = false
        useToken = true
        plainSpeech = false
        frontApp = null
        inGame = false
        lastLook = null
        startedAt = SystemClock.uptimeMillis()
        lastActive = startedAt
        SkydiveService.start(context)
        listening = audio.start { pcm -> if (setUp && !paused) socket?.send(LiveProtocol.audio(Base64.encodeToString(pcm, Base64.NO_WRAP))) }
        ScreenAgent.skydive(true)
        connect(key)
        return true
    }

    @MainThread
    fun stop() {
        if (state == State.Off) return
        state = State.Off
        setUp = false
        resume = false
        frames?.cancel()
        frames = null
        calls.values.forEach { it.cancel() }
        calls.clear()
        reviewed?.complete(false)
        review = null
        listening = false
        audio.stop()
        socket?.let { s -> scope.launch(Dispatchers.IO) { runCatching { s.close(1000, "") } } }
        socket = null
        saveUsage()
        SkydiveService.stop(context)
        ScreenAgent.skydive(false)
    }

    @MainThread
    fun answerReview(yes: Boolean) {
        reviewed?.complete(yes)
    }

    private fun fail(reason: String): Boolean {
        error = reason
        val shown = state != State.Off
        stop()
        if (shown) Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
        return false
    }

    private fun connect(key: String) {
        val instruction = instruction()
        val speech = if (plainSpeech) null else voice
        val language = if (plainSpeech || !matchLanguage) null else Locale.getDefault().toLanguageTag()
        scope.launch(Dispatchers.IO) {
            val closed =
                try {
                    val url = (if (useToken) token(key)?.let(LiveProtocol::tokenUrl) else null) ?: LiveProtocol.url(key).also { useToken = false }
                    val ws = WebSocket.connect(url, maxMessage = MAX_MESSAGE)
                    socket = ws
                    ws.send(LiveProtocol.setup(model, instruction, handle, speech, language))
                    ws.listen(onText = ::received, onBinary = { received(it.toString(Charsets.UTF_8)) })
                } catch (e: IOException) {
                    Log.w(TAG, "the live connection failed", e)
                    WebSocket.Closed(-1, e.message ?: "")
                }
            withContext(Dispatchers.Main) { closed(key, closed) }
        }
    }

    @WorkerThread
    private fun token(key: String): String? =
        runCatching {
            val c = openHttp(LiveProtocol.TOKENS)
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", key)
                c.outputStream.use { it.write(LiveProtocol.tokenRequest(System.currentTimeMillis()).toByteArray()) }
                if (c.responseCode != 200) return@runCatching null
                LiveProtocol.tokenName(c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
            } finally {
                c.disconnect()
            }
        }.onFailure { Log.w(TAG, "no short-lived token", it) }.getOrNull()

    private fun instruction(): String {
        val tasks = taskNames()
        val saved = if (tasks.isEmpty()) "" else " Saved tasks that run in seconds with the screen tool, \"run <name>\": ${tasks.joinToString(", ")}."
        return INSTRUCTION + saved
    }

    private fun received(message: String) {
        val events = LiveProtocol.read(message)
        for (e in events) {
            if (e is LiveEvent.Audio) {
                runCatching { Base64.decode(e.base64, Base64.DEFAULT).also { spokeBytes.addAndGet(it.size.toLong()) }.let(audio::play) }
            }
        }
        if (events.isNotEmpty()) scope.launch(Dispatchers.Main) { for (e in events) handle(e) }
    }

    @MainThread
    private fun handle(e: LiveEvent) {
        if (state == State.Off) return
        if (e is LiveEvent.Heard || e is LiveEvent.Said || e is LiveEvent.Call || e is LiveEvent.Audio) lastActive = SystemClock.uptimeMillis()
        when (e) {
            LiveEvent.Ready -> {
                setUp = true
                connected = true
                retries = 0
                state = State.Listening
                if (frames == null) frames = scope.launch { watch() }
                if (!greeted) {
                    greeted = true
                    socket?.send(LiveProtocol.text(HELLO))
                }
            }
            is LiveEvent.Audio -> if (state != State.Acting) state = State.Speaking
            LiveEvent.Interrupted -> {
                audio.flush()
                state = State.Listening
            }
            LiveEvent.TurnDone -> {
                heard.clear()
                if (state != State.Acting) state = State.Listening
            }
            is LiveEvent.Heard -> {
                heard.append(' ').append(e.text)
                say(true, e.text)
            }
            is LiveEvent.Said -> say(false, e.text)
            is LiveEvent.Call -> {
                state = State.Acting
                calls[e.id] =
                    scope.launch {
                        val response = withContext(Dispatchers.Default) { runCatching { tool(e.name, e.args) }.getOrElse { JSONObject().put("error", it.message ?: "failed") } }
                        socket?.send(LiveProtocol.answer(e.id, e.name, response))
                        calls.remove(e.id)
                        if (calls.isEmpty() && state == State.Acting) state = State.Listening
                        sendFrame(force = true)
                    }
            }
            is LiveEvent.Cancelled -> e.ids.forEach { calls.remove(it)?.cancel() }
            LiveEvent.GoingAway -> resume = true
            is LiveEvent.Resumable -> handle = e.handle
        }
    }

    private fun say(
        user: Boolean,
        text: String,
    ) {
        val last = lines.lastOrNull()
        if (last != null && last.first == user) lines[lines.lastIndex] = user to (last.second + text) else lines += user to text.trimStart()
        while (lines.size > MAX_LINES) lines.removeAt(0)
    }

    @MainThread
    private fun closed(
        key: String,
        closed: WebSocket.Closed,
    ) {
        if (state == State.Off) return
        socket = null
        setUp = false
        val reason = closed.reason
        when {
            resume && handle != null -> {
                resume = false
                connect(key)
            }
            !connected && useToken -> {
                useToken = false
                connect(key)
            }
            !connected && !plainSpeech && (voice != null || matchLanguage) && SPEECH_PROBLEM.containsMatchIn(reason) -> {
                plainSpeech = true
                connect(key)
            }
            !connected && model == LiveProtocol.MODEL && MODEL_PROBLEM.containsMatchIn(reason) -> {
                model = LiveProtocol.FALLBACK_MODEL
                connect(key)
            }
            connected && retries < MAX_RETRIES && !REFUSED.containsMatchIn(reason) -> {
                retries++
                scope.launch {
                    delay(RETRY_MS * retries)
                    if (state != State.Off && socket == null) connect(key)
                }
            }
            else -> fail(context.getString(R.string.skydive_closed, reason.ifBlank { closed.code.toString() }))
        }
    }

    private suspend fun watch() {
        var ticks = 0
        while (scope.isActive && state != State.Off) {
            val power = context.getSystemService(PowerManager::class.java)
            val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
            paused = idleStop() && (power?.isInteractive == false || locked)
            val now = SystemClock.uptimeMillis()
            if (idleStop() && now - lastActive > IDLE_MS && calls.isEmpty() && review == null) {
                fail(context.getString(R.string.skydive_idle))
                return
            }
            if (!paused) {
                if (setUp) listenedMs += FRAME_MS
                noteApp()
                sendFrame(force = inGame)
            }
            if (++ticks % SAVE_TICKS == 0) saveUsage()
            delay(FRAME_MS)
        }
    }

    private fun noteApp() {
        if (!setUp) return
        val front = ScreenAgent.control?.front() ?: return
        if (front.pkg == frontApp || front.pkg == context.packageName) return
        frontApp = front.pkg
        val game = gameMode() && isGame(front.pkg)
        if (inGame && !game) socket?.send(LiveProtocol.text(GAME_OVER))
        inGame = game
        val notes = notesOf(front.pkg)
        val parts = listOfNotNull(if (game) GAME_ON else null, if (notes.isEmpty()) null else "Notes saved for this app: ${notes.joinToString("; ")}")
        if (parts.isNotEmpty()) socket?.send(LiveProtocol.text("(Now in ${front.label}. ${parts.joinToString(" ")})"))
    }

    private fun isGame(pkg: String): Boolean =
        GAME_NAME.containsMatchIn(pkg) ||
            runCatching { context.packageManager.getApplicationInfo(pkg, 0).category == android.content.pm.ApplicationInfo.CATEGORY_GAME }.getOrDefault(false)

    private suspend fun sendFrame(force: Boolean) {
        if (!setUp || paused) return
        val c = ScreenAgent.control?.takeUnless { it.locked() } ?: return
        val bytes = c.glance(FRAME_EDGE, FRAME_QUALITY) ?: return
        val look = withContext(Dispatchers.Default) { look(bytes) }
        val now = SystemClock.uptimeMillis()
        if (!force && look != null && lastLook?.let { same(it, look) } == true && now - lastFrameAt < SAME_FRAME_MS) return
        lastLook = look
        lastFrameAt = now
        socket?.send(LiveProtocol.frame(Base64.encodeToString(bytes, Base64.NO_WRAP)))
        framesSent++
    }

    private fun look(jpeg: ByteArray): IntArray? {
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = LOOK_SAMPLE }) ?: return null
        val tiny = Bitmap.createScaledBitmap(bitmap, LOOK_SIDE, LOOK_SIDE, true)
        val pixels = IntArray(LOOK_SIDE * LOOK_SIDE)
        tiny.getPixels(pixels, 0, LOOK_SIDE, 0, 0, LOOK_SIDE, LOOK_SIDE)
        if (tiny !== bitmap) tiny.recycle()
        bitmap.recycle()
        return IntArray(pixels.size) { i -> pixels[i].let { (Color.red(it) * 3 + Color.green(it) * 6 + Color.blue(it)) / 10 } }
    }

    private fun same(
        a: IntArray,
        b: IntArray,
    ): Boolean {
        var changed = 0
        for (i in a.indices) if (kotlin.math.abs(a[i] - b[i]) > LOOK_STEP) changed++
        return changed * 100 < a.size * LOOK_CHANGED_PERCENT
    }

    private suspend fun tool(
        name: String,
        args: JSONObject,
    ): JSONObject {
        val cmds = commands()
        suspend fun run(words: List<String>) = JSONObject().put("result", cmds.run(words).text.take(MAX_RESULT))
        return when (name) {
            "read_screen" -> run(listOf("dump"))
            "tap" -> {
                val target = args.optString("target")
                gate(labelOf(target), args) ?: run(listOf("tap") + targetWords(target))
            }
            "type_text" -> {
                val target = args.optString("target").takeIf { it.isNotBlank() }
                val label = target?.let { labelOf(it) }
                gate(label?.takeIf { args.optBoolean("enter") }, args)?.let { return it }
                if (target != null) cmds.run(listOf("tap") + targetWords(target))
                val typed = run(listOf("type", args.optString("text")))
                if (args.optBoolean("enter")) run(listOf("key", "enter")) else typed
            }
            "scroll" -> run(listOf("scroll", args.optString("direction").lowercase()))
            "go" -> run(listOf(args.optString("place").lowercase().let { if (it == "recent" || it == "recent apps") "recents" else it }))
            "open_app" -> run(listOf("open", args.optString("name")))
            "highlight" -> highlight(args.optString("target"), args.optString("label").takeIf { it.isNotBlank() })
            "screen" -> {
                val words = splitStep(args.optString("command")) ?: return JSONObject().put("error", "quotes don't close")
                if (words.firstOrNull() in setOf("tap", "hold")) gate(labelOf(words.drop(1).joinToString(" ")), args)?.let { return it }
                run(words)
            }
            "game" -> JSONObject().put("result", gameCommand(splitStep(args.optString("command")).orEmpty()).text.take(MAX_RESULT))
            else -> JSONObject().put("error", "no tool called $name")
        }
    }

    private suspend fun gate(
        label: String?,
        args: JSONObject,
    ): JSONObject? {
        if (label == null || !SENSITIVE.containsMatchIn(label)) return null
        if (!args.optBoolean("confirmed")) {
            return JSONObject().put("needs_confirmation", "Ask the user out loud whether to \"$label\", and call again with confirmed=true once they say yes.")
        }
        if (withContext(Dispatchers.Main) { YES.containsMatchIn(heard).also { if (it) heard.clear() } }) return null
        val answer = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            reviewed = answer
            review = label
        }
        val yes = withTimeoutOrNull(REVIEW_MS) { answer.await() } == true
        withContext(Dispatchers.Main) {
            review = null
            reviewed = null
            heard.clear()
        }
        return if (yes) null else JSONObject().put("declined", "The user didn't allow \"$label\"; don't do it.")
    }

    private fun targetWords(target: String): List<String> {
        val parts = target.trim().split(Regex("\\s+"))
        return if (parts.size == 2 && parts.all { POINT.matches(it) }) parts else listOf(target.trim())
    }

    private suspend fun labelOf(target: String): String? {
        val c = ScreenAgent.control ?: return null
        val view = c.read() ?: return target
        val parts = target.trim().split(Regex("\\s+"))
        val node =
            when {
                parts.size == 1 && target.trim().toIntOrNull() != null -> view.ids.indexOf(target.trim().toInt()).takeIf { it >= 0 }?.let(view.nodes::get)
                parts.size == 2 && parts.all { POINT.matches(it) } -> point(c, parts)?.let { (x, y) -> view.nodes.filter { it.click && x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] }.minByOrNull { area(it) } }
                else -> null
            }
        return node?.said?.joinToString(" ") ?: target
    }

    private suspend fun highlight(
        target: String,
        label: String?,
    ): JSONObject {
        val c = ScreenAgent.control ?: return JSONObject().put("error", "screen access is off")
        val view = c.read()
        val parts = target.trim().split(Regex("\\s+"))
        val area =
            when {
                parts.size == 2 && parts.all { POINT.matches(it) } -> point(c, parts)?.let { (x, y) -> Rect(x - DOT, y - DOT, x + DOT, y + DOT) }
                view == null -> null
                target.trim().toIntOrNull() != null -> view.ids.indexOf(target.trim().toInt()).takeIf { it >= 0 }?.let { rect(view.nodes[it]) }
                else -> view.nodes.filter { n -> n.said.any { it.equals(target.trim(), ignoreCase = true) } }.ifEmpty { view.nodes.filter { n -> n.said.any { it.contains(target.trim(), ignoreCase = true) } } }.minByOrNull { area(it) }?.let(::rect)
            } ?: return JSONObject().put("error", "nothing on the screen matches \"$target\"; read_screen first")
        withContext(Dispatchers.Main) { ScreenAgent.pointAt(area, label) }
        return JSONObject().put("result", "pointing at it")
    }

    private fun point(
        c: ScreenControl,
        parts: List<String>,
    ): Pair<Int, Int>? {
        val (w, h) = c.size() ?: (0 to 0)
        fun one(
            s: String,
            of: Int,
        ) = if (s.endsWith("%")) s.dropLast(1).toFloatOrNull()?.let { (it / 100f * of).toInt() } else s.toFloatOrNull()?.toInt()
        return one(parts[0], w)?.let { x -> one(parts[1], h)?.let { y -> x to y } }
    }

    private fun rect(n: ScreenNode) = Rect(n.bounds[0], n.bounds[1], n.bounds[2], n.bounds[3])

    private fun area(n: ScreenNode) = (n.bounds[2] - n.bounds[0]).toLong() * (n.bounds[3] - n.bounds[1])

    companion object {
        private const val TAG = "skydive"
        private const val KEY = "key"
        private const val FRAME_MS = 1_000L
        private const val SAME_FRAME_MS = 10_000L
        private const val FRAME_EDGE = 1024
        private const val FRAME_QUALITY = 70
        private const val LOOK_SAMPLE = 8
        private const val LOOK_SIDE = 24
        private const val LOOK_STEP = 24
        private const val LOOK_CHANGED_PERCENT = 2
        private const val IDLE_MS = 2 * 60_000L
        private const val SAVE_TICKS = 30
        private const val SLID = "slid"
        private const val NOT_FOUND = "not found"
        private const val UNREACHABLE = "unreachable:"
        private val GAME_NAME = Regex("balatro", RegexOption.IGNORE_CASE)
        private const val GAME_ON =
            "Game mode: play fast. Don't narrate each move; speak only when the user asks or something needs them. " +
                "When you're sure of the next taps, make them one after another without waiting for a new frame. " +
                "For Balatro, read the hand once, call the game tool, then tap the cards it picks and play or discard in one go."
        private const val GAME_OVER = "(Left the game; talk normally again.)"
        private const val VOICE = "voice"
        private const val LANGUAGE = "language"
        val VOICES = listOf("Puck", "Charon", "Kore", "Fenrir", "Aoede", "Leda", "Orus", "Zephyr")
        private val SPEECH_PROBLEM = Regex("voice|language|speech", RegexOption.IGNORE_CASE)
        private const val REVIEW_MS = 30_000L
        private const val MAX_RESULT = 6_000
        private const val MAX_LINES = 40
        private const val MAX_MESSAGE = 8 * 1024 * 1024
        private const val DOT = 40
        private const val MAX_RETRIES = 3
        private const val RETRY_MS = 1_000L
        private val REFUSED = Regex("api key|quota|exhausted|billing|permission|invalid", RegexOption.IGNORE_CASE)
        private const val HELLO = "(The user just turned you on. Say hi in a few words and ask what to do.)"
        private val POINT = Regex("^\\d+(\\.\\d+)?%?$")
        private val MODEL_PROBLEM = Regex("model|not found|not supported|permission|unavailable", RegexOption.IGNORE_CASE)
        val SENSITIVE = Regex("\\b(send|post|delete|remove|erase|pay|purchase|buy|order|checkout|check out|confirm|uninstall|transfer|subscribe|submit|place order|book)\\b", RegexOption.IGNORE_CASE)
        val YES = Regex("\\b(yes|yeah|yep|sure|go ahead|do it|okay|ok|confirm|send it|please do)\\b", RegexOption.IGNORE_CASE)
        private const val INSTRUCTION =
            "You are Skydive, a voice agent living on the user's Android phone. You see the phone's screen as live video, about one frame a second, " +
                "and you act on it with tools while you talk with the user. Speak briefly and naturally, like a friend sitting next to them; they can interrupt you any time. " +
                "Work one step at a time: act, look at the next frame or the tool's result, then go on, saying in a few words what you did. " +
                "Before tapping, call read_screen to get exact numbered targets. When the user asks where to tap or how to do something themselves, point with highlight instead of tapping. " +
                "Ask out loud before sending a message, posting, deleting, paying, buying, ordering, confirming, uninstalling, or typing a password, and only then call the tool with confirmed=true. " +
                "If an app asks the user to allow you on the phone, tell them to tap allow. For Balatro, use the game tool to pick the best hand. " +
                "When you work out something about an app that would make the next time quicker, keep it with the screen tool, \"note <text>\", while that app is in front; " +
                "when the user wants something you just did again later, save it with \"save <name>\"."
    }
}
