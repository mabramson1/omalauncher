package dev.omalauncher.voice

import androidx.annotation.WorkerThread
import dev.omalauncher.net.openHttp
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.Base64

internal class GeminiVoice(
    private val key: () -> String?,
    private val now: () -> Long,
    private val open: (String) -> HttpURLConnection = { openHttp(it, CONNECT_MS, READ_MS) },
) {
    class Refused(
        val code: Int,
        message: String,
    ) : IOException(message)

    private var model = 0

    @Volatile private var restsUntil = 0L

    fun retry() {
        restsUntil = 0
    }

    @WorkerThread
    fun read(
        text: String,
        voice: String,
        wanted: () -> Boolean,
        heard: (FloatArray) -> Unit,
    ) {
        if (now() < restsUntil) throw IOException("resting after the last failure")
        val key = key() ?: throw Refused(0, "no Gemini key")
        try {
            while (true) {
                try {
                    return ask(key, MODELS[model], text, voice, wanted, heard)
                } catch (e: Refused) {
                    if (e.code !in UNKNOWN_MODEL || model == MODELS.lastIndex) throw e
                    model++
                }
            }
        } catch (e: IOException) {
            restsUntil = now() + if (e is Refused) REFUSED_MS else UNREACHED_MS
            throw e
        }
    }

    private fun ask(
        key: String,
        model: String,
        text: String,
        voice: String,
        wanted: () -> Boolean,
        heard: (FloatArray) -> Unit,
    ) {
        val c = open(ENDPOINT)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("x-goog-api-key", key)
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(request(model, text, voice).toString().toByteArray()) }
            val code = c.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                val body = c.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
                throw Refused(code, LiveProtocol.errorOf(body) ?: "HTTP $code")
            }
            var any = false
            c.inputStream.use { sounds(it, wanted) { samples -> any = true; heard(samples) } }
            if (!any && wanted()) throw IOException("no sound in the answer")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        val VOICES = listOf("Sulafat", "Achird", "Vindemiatrix", "Kore", "Puck", "Aoede", "Charon", "Leda", "Orus", "Zephyr")

        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        val MODELS = listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts", "gemini-3.1-flash-tts-preview")
        private const val STYLED = "gemini-3.8"
        private const val STYLE = "warm, natural and conversational"
        private val UNKNOWN_MODEL = setOf(400, 404)
        private const val CONNECT_MS = 3_000
        private const val READ_MS = 8_000
        private const val REFUSED_MS = 5 * 60_000L
        private const val UNREACHED_MS = 30_000L
        const val RATE = 24_000

        fun request(
            model: String,
            text: String,
            voice: String,
        ): JSONObject {
            val words = JSONObject().put("type", "text").put("text", text)
            if (model.startsWith(STYLED)) words.put("annotations", JSONArray().put(JSONObject().put("type", "speech_metadata").put("style", STYLE)))
            return JSONObject()
                .put("model", model)
                .put("input", JSONArray().put(JSONObject().put("type", "user_input").put("content", JSONArray().put(words))))
                .put("response_format", JSONObject().put("type", "audio"))
                .put("generation_config", JSONObject().put("speech_config", JSONArray().put(JSONObject().put("voice", voice))))
                .put("stream", true)
                .put("store", false)
        }

        fun sounds(
            input: InputStream,
            wanted: () -> Boolean,
            heard: (FloatArray) -> Unit,
        ) {
            var odd = ByteArray(0)
            val whole = StringBuilder()

            fun pcm(bytes: ByteArray) {
                val all = odd + if (odd.isEmpty()) bare(bytes) else bytes
                val even = all.size / 2 * 2
                odd = all.copyOfRange(even, all.size)
                if (even > 0) heard(FloatArray(even / 2) { ((all[it * 2 + 1].toInt() shl 8) or (all[it * 2].toInt() and 0xff)) / 32_768f })
            }

            fun event(json: String) {
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return
                LiveProtocol.errorOf(json)?.let { throw IOException(it) }
                audio(o).forEach(::pcm)
            }
            input.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!wanted()) return
                    if (line.startsWith("data:")) event(line.removePrefix("data:").trim()) else if (!line.startsWith("event:") && !line.startsWith(":")) whole.append(line)
                }
            }
            if (whole.isNotBlank()) event(whole.toString())
        }

        private fun audio(o: JSONObject): List<ByteArray> {
            if (o.optString("type") == "audio" && o.opt("data") is String) return listOf(Base64.getDecoder().decode(o.getString("data")))
            return listOf("delta", "step", "steps", "content").flatMap { name ->
                when (val v = o.opt(name)) {
                    is JSONObject -> audio(v)
                    is JSONArray -> (0 until v.length()).mapNotNull(v::optJSONObject).flatMap(::audio)
                    else -> emptyList()
                }
            }
        }

        private fun bare(bytes: ByteArray): ByteArray {
            if (bytes.size < 12 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "RIFF") return bytes
            var at = 12
            while (at + 8 <= bytes.size) {
                val size = (0..3).sumOf { (bytes[at + 4 + it].toInt() and 0xff) shl (8 * it) }
                if (String(bytes, at, 4, Charsets.ISO_8859_1) == "data") return bytes.copyOfRange(at + 8, bytes.size)
                if (size < 0) return bytes
                at += 8 + size + size % 2
            }
            return bytes
        }
    }
}
