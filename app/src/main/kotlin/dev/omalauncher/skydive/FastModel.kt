package dev.omalauncher.skydive

import androidx.annotation.WorkerThread
import dev.omalauncher.net.openHttp
import dev.omalauncher.voice.LiveProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class FastModel(
    private val key: () -> String?,
    private val open: (String) -> HttpURLConnection = { openHttp(it, CONNECT_MS, READ_MS) },
    private val now: () -> Long = System::currentTimeMillis,
    private val hedgeMs: (Level) -> Long = {
        when (it) {
            Level.Quick -> QUICK_HEDGE_MS
            Level.Sharp -> SHARP_HEDGE_MS
            Level.Web -> WEB_HEDGE_MS
        }
    },
) {
    class Refused(
        val code: Int,
        message: String,
    ) : IOException(message)

    enum class Level { Quick, Sharp, Web }

    class Request(
        val instruction: String,
        val text: String,
        val picture: ByteArray? = null,
        val level: Level = Level.Quick,
    )

    internal enum class Field(
        val names: List<String>,
    ) {
        Resolution(listOf("resolution")),
        Thinking(listOf("thinking")),
        Length(listOf("max_output", "generation_config")),
        Instruction(listOf("system_instruction")),
    }

    internal class Model(
        val name: String,
        val thinking: String,
        val most: Int,
        val readPrice: Double,
        val writePrice: Double,
    ) {
        @Volatile var left = emptySet<Field>()

        @Volatile var gone = false

        @Volatile var restsUntil = 0L

        fun leaveOut(
            why: String,
            pictured: Boolean,
        ): Boolean {
            val next = Field.entries.filter { it !in left && (it != Field.Resolution || pictured) }
            val field = next.firstOrNull { f -> f.names.any { it in why } } ?: next.firstOrNull() ?: return false
            left = left + field
            return true
        }
    }

    private val levels = levels()

    private val spent = AtomicLong()

    fun takeSpent(): Long = spent.getAndSet(0)

    private val searches = AtomicInteger()

    fun takeSearches(): Int = searches.getAndSet(0)

    suspend fun search(
        scope: CoroutineScope,
        question: String,
        about: String = nowAndHere(),
    ): String? {
        val lines = start(scope, Request(SEARCH + about, question, level = Level.Web))
        return try {
            withTimeoutOrNull(SEARCH_MS) { buildList { while (true) add(lines.next() ?: break) } }?.joinToString(" ")?.let(::spoken)?.takeIf { it.isNotEmpty() }
        } catch (_: IOException) {
            null
        } finally {
            lines.stop()
        }
    }

    @Volatile var limitedAt = 0L
        private set

    fun start(
        scope: CoroutineScope,
        request: Request,
    ): Lines {
        val lines = Channel<String>(Channel.UNLIMITED)
        val race = Race()
        var spare: Job? = null

        fun run(
            call: Call,
            avoid: Call?,
        ) = scope.launch(Dispatchers.IO) {
            val trouble =
                try {
                    ask(request, call, avoid?.model) { line -> if (race.mine(call)) lines.trySend(line) }
                    null
                } catch (e: IOException) {
                    e
                } catch (e: Exception) {
                    IOException(e.message ?: e.javaClass.simpleName, e)
                }
            if (race.over(call, trouble)) {
                spare?.cancel()
                lines.close(if (race.stopped) null else race.trouble)
            }
        }
        val first = Call().also(race::join)
        spare =
            scope.launch(Dispatchers.IO) {
                delay(hedgeMs(request.level))
                val other = levels.getValue(request.level).any { it !== first.model && !it.gone && it.restsUntil < now() }
                val second = Call()
                if (first.model != null && other && race.join(second)) run(second, first)
            }
        run(first, null)
        return object : Lines {
            override val by get() = race.winner?.model?.name.orEmpty()

            override suspend fun next(): String? = lines.receiveCatching().let { r -> r.exceptionOrNull()?.let { throw it } ?: r.getOrNull() }

            override fun stop() {
                if (lines.isClosedForSend) return
                spare.cancel()
                val calls = race.stop()
                scope.launch(Dispatchers.IO) { calls.forEach(Call::cut) }
            }
        }
    }

    private class Race {
        private val calls = ArrayList<Call>()
        private var running = 0

        @Volatile var winner: Call? = null
            private set

        @Volatile var trouble: IOException? = null
            private set

        @Volatile var stopped = false
            private set

        private var ended = false

        @Synchronized
        fun join(call: Call): Boolean {
            if (ended || stopped || winner != null) return false
            calls += call
            running++
            return true
        }

        fun mine(call: Call): Boolean {
            val losers =
                synchronized(this) {
                    if (winner != null) return winner === call
                    winner = call
                    calls.filter { it !== call }.onEach { it.stopped = true }
                }
            losers.forEach(Call::cut)
            return true
        }

        @Synchronized
        fun over(
            call: Call,
            why: IOException?,
        ): Boolean {
            running--
            if (ended || (winner != null && winner !== call)) return false
            if (winner == null && why != null && running > 0) return false
            ended = true
            trouble = why
            calls.filter { it !== call }.forEach { it.stopped = true }
            return true
        }

        @Synchronized
        fun stop(): List<Call> {
            stopped = true
            return calls.onEach { it.stopped = true }.toList()
        }
    }

    interface Lines {
        val by: String get() = ""

        suspend fun next(): String?

        fun stop()
    }

    internal class Call {
        @Volatile var stopped = false

        @Volatile var model: Model? = null

        @Volatile var connection: HttpURLConnection? = null

        fun cut() {
            runCatching { connection?.disconnect() }
        }
    }

    @WorkerThread
    fun warm() {
        val key = key() ?: return
        val models = levels.getValue(Level.Quick)
        while (true) {
            val m = models.firstOrNull { !it.gone } ?: return
            val c = open(LiveProtocol.MODELS + m.name)
            c.setRequestProperty("x-goog-api-key", key)
            val code = c.responseCode
            (if (code == HttpURLConnection.HTTP_OK) c.inputStream else c.errorStream)?.use { it.readBytes() }
            if (code != HttpURLConnection.HTTP_NOT_FOUND || m === models.last()) return
            m.gone = true
        }
    }

    private fun pick(
        level: Level,
        tried: Set<Model>,
        avoid: Model?,
    ): Model? {
        val all = levels.getValue(level).filter { it !in tried }
        return all.sortedBy { (if (it.gone) 4 else 0) + (if (it === avoid) 2 else 0) + (if (it.restsUntil > now()) 1 else 0) }.firstOrNull()
    }

    @WorkerThread
    fun ask(
        request: Request,
        call: Call = Call(),
        avoid: Model? = null,
        line: (String) -> Unit,
    ) {
        val key = key() ?: throw Refused(0, "no Gemini key")
        val tried = HashSet<Model>()
        var last = Refused(HttpURLConnection.HTTP_NOT_FOUND, "no such model")
        while (!call.stopped) {
            val m = pick(request.level, tried, avoid) ?: throw last
            try {
                return once(key, m, request, call, line)
            } catch (e: Refused) {
                last = e
                val why = e.message.orEmpty()
                when {
                    e.code == HttpURLConnection.HTTP_BAD_REQUEST && BAD_KEY in why -> throw e
                    e.code == HttpURLConnection.HTTP_BAD_REQUEST && m.leaveOut(why, request.picture != null) -> Unit
                    e.code == LIMITED -> {
                        limitedAt = now()
                        m.restsUntil = now() + REST_MS
                        tried += m
                    }
                    e.code in BUSY || e.code in UNKNOWN_MODEL -> {
                        if (e.code == HttpURLConnection.HTTP_NOT_FOUND) m.gone = true
                        tried += m
                    }
                    else -> throw e
                }
            }
        }
    }

    private fun once(
        key: String,
        model: Model,
        request: Request,
        call: Call,
        line: (String) -> Unit,
    ) {
        val c = open(ENDPOINT)
        call.model = model
        call.connection = c
        if (request.level != Level.Quick) c.readTimeout = SHARP_READ_MS
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("x-goog-api-key", key)
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body(model, request).toString().toByteArray()) }
        val code = c.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            val said = c.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
            throw Refused(code, LiveProtocol.errorOf(said) ?: "HTTP $code")
        }
        c.inputStream.use { input ->
            lines(input, { !call.stopped }, line, searched = { searches.addAndGet(it) }) { read, wrote -> spent.addAndGet((read * model.readPrice + wrote * model.writePrice).toLong()) }
        }
    }

    companion object {
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        private const val CONNECT_MS = 4_000
        private const val READ_MS = 12_000
        private const val SHARP_READ_MS = 40_000
        private const val QUICK_HEDGE_MS = 2_500L
        private const val SHARP_HEDGE_MS = 10_000L
        private const val WEB_HEDGE_MS = 6_000L
        private const val SEARCH_MS = 25_000L
        private const val FREE_SEARCHES = 5_000
        private const val SEARCH_PRICE = 14_000L
        private const val SEARCH =
            "Answer the question from what the search finds, for reading out loud: one or two short sentences with the number, name or date first. No links, sources, lists or markdown. If it isn't known, say so in a few words. "
        private val CITED = Regex("\\s*\\[(?:\\d+(?:\\.\\d+)*(?:,\\s*)?)+\\]")
        private val MARKS = Regex("\\*\\*|__|`|^#+\\s*")
        private val LINKED = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")

        internal fun nowAndHere(): String = ZonedDateTime.now().let { "Now it's ${NOW.format(it)} for the user, time zone ${it.zone.id}." }

        private val NOW = DateTimeFormatter.ofPattern("EEEE, MMMM d yyyy, HH:mm", Locale.ENGLISH)

        internal fun spoken(answer: String) = answer.replace(LINKED, "$1").replace(CITED, "").replace(MARKS, "").trim()

        internal fun searchCost(
            before: Int,
            searches: Int,
        ): Long = (before + searches - maxOf(before, FREE_SEARCHES)).coerceAtLeast(0) * SEARCH_PRICE

        private const val REST_MS = 20_000L
        private const val QUICK_MOST = 600
        private const val SHARP_MOST = 8_000
        private const val LIMITED = 429
        private const val BAD_KEY = "API key"
        private val BUSY = setOf(500, 502, 503, 504)
        private val UNKNOWN_MODEL = setOf(400, 403, 404)

        internal fun levels(): Map<Level, List<Model>> =
            mapOf(
                Level.Quick to listOf(Model("gemini-helium", "minimal", QUICK_MOST, 1.50, 7.50), Model("gemini-3.5-flash-lite", "minimal", QUICK_MOST, 0.30, 2.50)),
                Level.Sharp to listOf(Model("gemini-helium", "medium", SHARP_MOST, 1.50, 7.50), Model("gemini-3.8-flash", "medium", SHARP_MOST, 1.50, 7.50)),
                Level.Web to listOf(Model("gemini-3.8-flash", "medium", SHARP_MOST, 1.50, 7.50), Model("gemini-3.5-flash-lite", "medium", SHARP_MOST, 0.30, 2.50)),
            )

        internal fun body(
            model: Model,
            request: Request,
        ): JSONObject {
            val left = model.left
            val input = JSONArray().put(JSONObject().put("type", "text").put("text", if (Field.Instruction in left) request.instruction + "\n\n" + request.text else request.text))
            request.picture?.let {
                val picture = JSONObject().put("type", "image").put("data", Base64.getEncoder().encodeToString(it)).put("mime_type", "image/jpeg")
                if (Field.Resolution !in left) picture.put("resolution", "high")
                input.put(picture)
            }
            val all = JSONObject().put("model", model.name).put("input", input).put("stream", true).put("store", false)
            if (Field.Instruction !in left) all.put("system_instruction", request.instruction)
            if (request.level == Level.Web) all.put("tools", JSONArray().put(JSONObject().put("type", "google_search")))
            val how = JSONObject()
            if (Field.Thinking !in left) how.put("thinking_level", model.thinking)
            if (Field.Length !in left) how.put("max_output_tokens", model.most)
            if (how.length() > 0) all.put("generation_config", how)
            return all
        }

        fun lines(
            input: InputStream,
            wanted: () -> Boolean,
            line: (String) -> Unit,
            searched: (Int) -> Unit = {},
            used: (Long, Long) -> Unit = { _, _ -> },
        ) {
            val text = StringBuilder()
            val whole = StringBuilder()

            fun add(piece: String) {
                text.append(piece)
                while (true) {
                    val end = text.indexOf("\n").takeIf { it >= 0 } ?: break
                    text.substring(0, end).trim().takeIf { it.isNotEmpty() }?.let(line)
                    text.delete(0, end + 1)
                }
            }

            fun event(json: String) {
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return
                LiveProtocol.errorOf(json)?.let { throw IOException(it) }
                said(o).forEach(::add)
                queries(o).takeIf { it > 0 }?.let(searched)
                (o.optJSONObject("interaction") ?: o).optJSONObject("usage")?.let { u -> used(u.optLong("total_input_tokens"), u.optLong("total_output_tokens") + u.optLong("total_thought_tokens")) }
            }
            input.bufferedReader().useLines { all ->
                for (l in all) {
                    if (!wanted()) return
                    if (l.startsWith("data:")) event(l.removePrefix("data:").trim()) else if (!l.startsWith("event:") && !l.startsWith(":")) whole.append(l)
                }
            }
            if (whole.isNotBlank()) event(whole.toString())
            text.toString().trim().takeIf { it.isNotEmpty() }?.let(line)
        }

        private fun queries(o: JSONObject): Int =
            if (o.optString("type") == "google_search_call") {
                o.optJSONObject("arguments")?.optJSONArray("queries")?.length() ?: 0
            } else {
                listOf("delta", "steps", "step").sumOf { name ->
                    when (val v = o.opt(name)) {
                        is JSONObject -> queries(v)
                        is JSONArray -> (0 until v.length()).mapNotNull(v::optJSONObject).sumOf(::queries)
                        else -> 0
                    }
                }
            }

        private fun said(o: JSONObject): List<String> {
            if (o.optString("type") == "text" && o.opt("text") is String) return listOf(o.getString("text"))
            if (o.optString("type").startsWith("thought")) return emptyList()
            return listOf("delta", "steps", "content").flatMap { name ->
                when (val v = o.opt(name)) {
                    is JSONObject -> said(v)
                    is JSONArray -> (0 until v.length()).mapNotNull(v::optJSONObject).flatMap(::said)
                    else -> emptyList()
                }
            }
        }
    }
}
