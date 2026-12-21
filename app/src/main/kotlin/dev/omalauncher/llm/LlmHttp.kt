package dev.omalauncher.llm

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

class HttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    fun bearer(): String? = headers["authorization"]?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
}

fun interface ChatEngine {
    fun generate(
        messages: JSONArray,
        maxTokens: Int,
        onText: (String) -> Boolean,
    ): String
}

class EngineFailure(
    message: String,
) : IOException(message)

object LlmHttp {
    const val MAX_BODY = 1 shl 20
    const val DEFAULT_MAX_TOKENS = 768
    const val MAX_TOKENS = 2048

    fun read(input: InputStream): HttpRequest? {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input)
        val requestLine = line(buffered) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 3) throw IOException("bad request line")
        val headers = mutableMapOf<String, String>()
        while (true) {
            val h = line(buffered) ?: throw IOException("headers cut off")
            if (h.isEmpty()) break
            val colon = h.indexOf(':')
            if (colon > 0) headers[h.substring(0, colon).trim().lowercase()] = h.substring(colon + 1).trim()
            if (headers.size > 64) throw IOException("too many headers")
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 0..MAX_BODY) throw IOException("body too large")
        val body = ByteArray(length)
        var off = 0
        while (off < length) {
            val n = buffered.read(body, off, length - off)
            if (n < 0) throw IOException("body cut off")
            off += n
        }
        return HttpRequest(parts[0].uppercase(), parts[1].substringBefore('?'), headers, body)
    }

    private fun line(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString(Charsets.ISO_8859_1.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) throw IOException("line too long")
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    fun authorized(
        request: HttpRequest,
        key: String,
    ): Boolean {
        val given = request.bearer() ?: return false
        return MessageDigest.isEqual(given.toByteArray(), key.toByteArray())
    }

    fun messages(body: JSONObject): JSONArray {
        val input = body.optJSONArray("messages") ?: throw IllegalArgumentException("messages is required")
        val out = JSONArray()
        for (i in 0 until input.length()) {
            val m = input.getJSONObject(i)
            val role = m.optString("role").ifEmpty { throw IllegalArgumentException("message $i has no role") }
            val content =
                when (val c = m.opt("content")) {
                    is String -> c
                    is JSONArray -> (0 until c.length()).mapNotNull { j -> c.optJSONObject(j)?.takeIf { it.optString("type") == "text" }?.optString("text") }.joinToString("\n")
                    null, JSONObject.NULL -> ""
                    else -> c.toString()
                }
            out.put(JSONObject().put("role", if (role == "developer") "system" else role).put("content", content))
        }
        if (out.length() == 0) throw IllegalArgumentException("messages is empty")
        return out
    }

    fun maxTokens(body: JSONObject): Int {
        val asked = if (body.has("max_completion_tokens")) body.optInt("max_completion_tokens") else body.optInt("max_tokens", DEFAULT_MAX_TOKENS)
        return asked.coerceIn(1, MAX_TOKENS)
    }

    fun completion(
        id: String,
        model: String,
        created: Long,
        text: String,
    ): JSONObject =
        JSONObject()
            .put("id", id)
            .put("object", "chat.completion")
            .put("created", created)
            .put("model", model)
            .put(
                "choices",
                JSONArray().put(
                    JSONObject()
                        .put("index", 0)
                        .put("message", JSONObject().put("role", "assistant").put("content", text))
                        .put("finish_reason", "stop"),
                ),
            )

    fun chunk(
        id: String,
        model: String,
        created: Long,
        delta: JSONObject,
        finish: String?,
    ): JSONObject =
        JSONObject()
            .put("id", id)
            .put("object", "chat.completion.chunk")
            .put("created", created)
            .put("model", model)
            .put("choices", JSONArray().put(JSONObject().put("index", 0).put("delta", delta).put("finish_reason", finish ?: JSONObject.NULL)))

    fun models(model: String?): JSONObject =
        JSONObject()
            .put("object", "list")
            .put("data", JSONArray().apply { if (model != null) put(JSONObject().put("id", model).put("object", "model").put("owned_by", "omalauncher")) })

    fun error(
        message: String,
        type: String,
    ): JSONObject = JSONObject().put("error", JSONObject().put("message", message).put("type", type))

    fun respond(
        out: OutputStream,
        status: Int,
        body: JSONObject,
    ) {
        val bytes = body.toString().toByteArray()
        out.write(head(status, "application/json", bytes.size.toString()).toByteArray())
        out.write(bytes)
        out.flush()
    }

    fun startStream(out: OutputStream) {
        out.write(head(200, "text/event-stream", null).toByteArray())
        out.flush()
    }

    fun event(
        out: OutputStream,
        data: String,
    ) {
        out.write("data: $data\n\n".toByteArray())
        out.flush()
    }

    private fun head(
        status: Int,
        type: String,
        length: String?,
    ): String =
        buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(REASONS[status] ?: "Status").append("\r\n")
            append("Content-Type: ").append(type).append("\r\n")
            if (length != null) append("Content-Length: ").append(length).append("\r\n")
            if (type == "text/event-stream") append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }

    private val REASONS = mapOf(200 to "OK", 400 to "Bad Request", 401 to "Unauthorized", 404 to "Not Found", 405 to "Method Not Allowed", 409 to "Conflict", 500 to "Internal Server Error", 503 to "Service Unavailable")

    fun completeUtf8(bytes: ByteArray): Int {
        var end = bytes.size
        var back = 0
        while (back < 4 && end - back - 1 >= 0) {
            val b = bytes[end - back - 1].toInt() and 0xff
            if (b and 0xC0 != 0x80) {
                val need =
                    when {
                        b and 0x80 == 0 -> 1
                        b and 0xE0 == 0xC0 -> 2
                        b and 0xF0 == 0xE0 -> 3
                        b and 0xF8 == 0xF0 -> 4
                        else -> 1
                    }
                return if (back + 1 >= need) end else end - back - 1
            }
            back++
        }
        return end
    }
}
