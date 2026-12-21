package dev.omalauncher.llm

import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread

class LlmServer(
    private val requestedPort: Int,
    private val key: () -> String,
    private val model: () -> String?,
    private val engine: ChatEngine,
    private val onActivity: () -> Unit = {},
) {
    @Volatile private var socket: ServerSocket? = null
    private val busy = ReentrantLock()

    val running: Boolean get() = socket?.isClosed == false

    val port: Int? get() = socket?.localPort

    fun start() {
        if (running) return
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort))
        socket = s
        thread(name = "llm-accept", isDaemon = true) {
            while (!s.isClosed) {
                val client =
                    try {
                        s.accept()
                    } catch (_: SocketException) {
                        break
                    }
                thread(name = "llm-request", isDaemon = true) { serve(client) }
            }
        }
    }

    fun stop() {
        socket?.close()
        socket = null
    }

    private fun serve(client: Socket) {
        client.use { c ->
            c.soTimeout = 30_000
            val out = c.getOutputStream()
            try {
                val request = LlmHttp.read(c.getInputStream()) ?: return
                onActivity()
                if (!LlmHttp.authorized(request, key())) return LlmHttp.respond(out, 401, LlmHttp.error("missing or wrong key", "invalid_api_key"))
                when {
                    request.path == "/v1/models" && request.method == "GET" -> LlmHttp.respond(out, 200, LlmHttp.models(model()))
                    request.path == "/v1/chat/completions" && request.method == "POST" -> chat(c, request)
                    request.path == "/v1/models" || request.path == "/v1/chat/completions" -> LlmHttp.respond(out, 405, LlmHttp.error("method not allowed", "invalid_request_error"))
                    else -> LlmHttp.respond(out, 404, LlmHttp.error("no such endpoint", "invalid_request_error"))
                }
            } catch (e: IOException) {
                Log.w(TAG, "request failed", e)
            }
        }
    }

    private fun chat(
        client: Socket,
        request: HttpRequest,
    ) {
        val out = client.getOutputStream()
        val name = model() ?: return LlmHttp.respond(out, 503, LlmHttp.error("no local model is installed and checked", "model_not_available"))
        val body =
            try {
                JSONObject(String(request.body))
            } catch (e: Exception) {
                return LlmHttp.respond(out, 400, LlmHttp.error("body isn't JSON: ${e.message}", "invalid_request_error"))
            }
        val messages =
            try {
                LlmHttp.messages(body)
            } catch (e: IllegalArgumentException) {
                return LlmHttp.respond(out, 400, LlmHttp.error(e.message ?: "bad messages", "invalid_request_error"))
            }
        val stream = body.optBoolean("stream")
        val id = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "").take(24)
        val created = System.currentTimeMillis() / 1000
        if (!busy.tryLock(WAIT_SECONDS, TimeUnit.SECONDS)) return LlmHttp.respond(out, 409, LlmHttp.error("the local model is busy", "server_busy"))
        try {
            client.soTimeout = 0
            if (stream) {
                LlmHttp.startStream(out)
                LlmHttp.event(out, LlmHttp.chunk(id, name, created, JSONObject().put("role", "assistant").put("content", ""), null).toString())
            }
            val text =
                try {
                    engine.generate(messages, LlmHttp.maxTokens(body)) { delta ->
                        onActivity()
                        if (!stream) return@generate true
                        runCatching { LlmHttp.event(out, LlmHttp.chunk(id, name, created, JSONObject().put("content", delta), null).toString()) }.isSuccess
                    }
                } catch (e: EngineFailure) {
                    if (stream) {
                        LlmHttp.event(out, LlmHttp.error(e.message ?: "engine failed", "engine_error").toString())
                        LlmHttp.event(out, "[DONE]")
                    } else {
                        LlmHttp.respond(out, 500, LlmHttp.error(e.message ?: "engine failed", "engine_error"))
                    }
                    return
                }
            if (stream) {
                LlmHttp.event(out, LlmHttp.chunk(id, name, created, JSONObject(), "stop").toString())
                LlmHttp.event(out, "[DONE]")
            } else {
                LlmHttp.respond(out, 200, LlmHttp.completion(id, name, created, text))
            }
        } finally {
            onActivity()
            busy.unlock()
        }
    }

    companion object {
        private const val TAG = "LlmServer"
        private const val WAIT_SECONDS = 180L
    }
}
