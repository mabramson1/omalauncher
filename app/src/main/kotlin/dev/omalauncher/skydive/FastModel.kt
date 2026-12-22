package dev.omalauncher.skydive

import androidx.annotation.WorkerThread
import dev.omalauncher.net.openHttp
import dev.omalauncher.voice.LiveProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong

internal class FastModel(
    private val key: () -> String?,
    private val open: (String) -> HttpURLConnection = { openHttp(it, CONNECT_MS, READ_MS) },
) {
    class Refused(
        val code: Int,
        message: String,
    ) : IOException(message)

    class Request(
        val instruction: String,
        val text: String,
        val picture: ByteArray? = null,
        val careful: Boolean = false,
    )

    private class Tier(
        val models: List<String>,
        val thinking: String,
        val readPrice: Double,
        val writePrice: Double,
    ) {
        @Volatile var at = 0
    }

    private val quick = Tier(listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite"), "minimal", 0.30, 2.50)

    private val careful = Tier(listOf("gemini-helium", "gemini-3.8-flash"), "low", 1.50, 7.50)

    @Volatile private var plain = false

    private val spent = AtomicLong()

    fun takeSpent(): Long = spent.getAndSet(0)

    fun start(
        scope: CoroutineScope,
        request: Request,
    ): Lines {
        val lines = Channel<String>(Channel.UNLIMITED)
        val call = Call()
        scope.launch(Dispatchers.IO) {
            try {
                ask(request, call) { lines.trySend(it) }
                lines.close()
            } catch (e: IOException) {
                lines.close(if (call.stopped) null else e)
            } catch (e: Exception) {
                lines.close(if (call.stopped) null else IOException(e.message ?: e.javaClass.simpleName, e))
            }
        }
        return object : Lines {
            override suspend fun next(): String? = lines.receiveCatching().let { r -> r.exceptionOrNull()?.let { throw it } ?: r.getOrNull() }

            override fun stop() {
                if (call.stopped || lines.isClosedForSend) return
                call.stopped = true
                scope.launch(Dispatchers.IO) { runCatching { call.connection?.disconnect() } }
            }
        }
    }

    interface Lines {
        suspend fun next(): String?

        fun stop()
    }

    internal class Call {
        @Volatile var stopped = false

        @Volatile var connection: HttpURLConnection? = null
    }

    @WorkerThread
    fun warm() {
        val key = key() ?: return
        while (true) {
            val c = open(LiveProtocol.MODELS + quick.models[quick.at])
            c.setRequestProperty("x-goog-api-key", key)
            val code = c.responseCode
            (if (code == HttpURLConnection.HTTP_OK) c.inputStream else c.errorStream)?.use { it.readBytes() }
            if (code != HttpURLConnection.HTTP_NOT_FOUND || quick.at == quick.models.lastIndex) return
            quick.at++
        }
    }

    @WorkerThread
    fun ask(
        request: Request,
        call: Call = Call(),
        line: (String) -> Unit,
    ) {
        val key = key() ?: throw Refused(0, "no Gemini key")
        val tier = if (request.careful) careful else quick
        var spare: String? = null
        while (true) {
            try {
                return once(key, tier, spare ?: tier.models[tier.at], request, call, line)
            } catch (e: Refused) {
                when {
                    e.code == HttpURLConnection.HTTP_BAD_REQUEST && !plain -> plain = true
                    e.code in BUSY && spare == null -> spare = tier.models.first { it != tier.models[tier.at] }
                    e.code in UNKNOWN_MODEL && spare == null && tier.at < tier.models.lastIndex -> tier.at++
                    else -> throw e
                }
            }
        }
    }

    private fun once(
        key: String,
        tier: Tier,
        model: String,
        request: Request,
        call: Call,
        line: (String) -> Unit,
    ) {
        val c = open(ENDPOINT)
        call.connection = c
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("x-goog-api-key", key)
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body(model, tier.thinking, request, plain).toString().toByteArray()) }
        val code = c.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            val said = c.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
            throw Refused(code, LiveProtocol.errorOf(said) ?: "HTTP $code")
        }
        c.inputStream.use { input ->
            lines(input, { !call.stopped }, line) { read, wrote -> spent.addAndGet((read * tier.readPrice + wrote * tier.writePrice).toLong()) }
        }
    }

    companion object {
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        private const val CONNECT_MS = 4_000
        private const val READ_MS = 12_000
        private const val MOST_WORDS = 400
        private val BUSY = setOf(429, 500, 502, 503, 504)
        private val UNKNOWN_MODEL = setOf(400, 403, 404)

        fun body(
            model: String,
            thinking: String,
            request: Request,
            plain: Boolean,
        ): JSONObject {
            val input = JSONArray().put(JSONObject().put("type", "text").put("text", if (plain) request.instruction + "\n\n" + request.text else request.text))
            request.picture?.let { input.put(JSONObject().put("type", "image").put("data", Base64.getEncoder().encodeToString(it)).put("mime_type", "image/jpeg")) }
            val all = JSONObject().put("model", model).put("input", input).put("stream", true).put("store", false)
            if (!plain) all.put("system_instruction", request.instruction).put("generation_config", JSONObject().put("thinking_level", thinking).put("max_output_tokens", MOST_WORDS))
            return all
        }

        fun lines(
            input: InputStream,
            wanted: () -> Boolean,
            line: (String) -> Unit,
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
