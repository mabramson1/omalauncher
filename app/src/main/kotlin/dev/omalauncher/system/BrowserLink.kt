package dev.omalauncher.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.linux.ComputerLink
import dev.omalauncher.linux.PhoneBridge
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Calendar
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

internal class BrowserLink(
    private val context: Context,
    private val scope: CoroutineScope,
    private val phone: () -> ComputerLink.Phone,
    private val clips: StateFlow<ComputerLink.Clip?>,
) {
    private val prefs = context.getSharedPreferences("browser-link", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    var code by mutableStateOf(prefs.getString(CODE, null) ?: freshCode())
        private set

    var computers by mutableStateOf(tokens().size)
        private set

    var address by mutableStateOf<String?>(null)
        private set

    var failure by mutableStateOf<String?>(null)
        private set

    @Volatile private var server: ServerSocket? = null
    private val attempts = Attempts(MAX_TRIES, TRY_WINDOW_MS)

    @MainThread
    fun start() {
        if (server != null) return
        scope.launch(Dispatchers.IO) { open() }
    }

    @MainThread
    fun stop() {
        server?.let { runCatching { it.close() } }
        server = null
        address = null
    }

    @MainThread
    fun newCode() {
        code = freshCode()
    }

    @MainThread
    fun forget() {
        prefs.edit { remove(TOKENS) }
        computers = 0
        newCode()
    }

    @MainThread
    fun refreshAddress() {
        val s = server ?: return
        address = url(s)
    }

    private fun freshCode(): String = "%06d".format(random.nextInt(1_000_000)).also { prefs.edit { putString(CODE, it) } }

    private fun tokens(): Set<String> = prefs.getStringSet(TOKENS, emptySet()).orEmpty()

    @Volatile private var secure = false

    @WorkerThread
    private fun open() {
        val tls = runCatching { listen(tlsServer()) }.onFailure { Log.w(TAG, "no TLS for the browser link", it) }.getOrNull()
        if (tls != null) {
            scope.launch(Dispatchers.IO) { accept(tls) }
            if (handshakes()) return serving(tls, true)
            Log.w(TAG, "the browser link's TLS failed with itself; serving plain HTTP")
            runCatching { tls.close() }
        }
        val plain =
            try {
                listen(ServerSocket())
            } catch (e: Exception) {
                Log.w(TAG, "can't listen on $PORT", e)
                scope.launch { failure = e.message ?: e.toString() }
                return
            }
        serving(plain, false)
        accept(plain)
    }

    private fun listen(socket: ServerSocket): ServerSocket {
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(PORT))
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
        return socket
    }

    private fun serving(
        socket: ServerSocket,
        tls: Boolean,
    ) {
        secure = tls
        server = socket
        scope.launch {
            failure = null
            address = url(socket)
        }
    }

    @WorkerThread
    private fun accept(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            scope.launch(Dispatchers.IO) { client.use { serve(it) } }
        }
    }

    @WorkerThread
    private fun handshakes(): Boolean =
        runCatching {
            val own = KeyStore.getInstance(KEYSTORE).apply { load(null) }.getCertificate(KEY_ALIAS) as X509Certificate
            val onlyOwn =
                object : X509TrustManager {
                    override fun checkClientTrusted(
                        chain: Array<out X509Certificate>,
                        authType: String,
                    ) = throw CertificateException("no clients")

                    override fun checkServerTrusted(
                        chain: Array<out X509Certificate>,
                        authType: String,
                    ) {
                        if (chain.firstOrNull() != own) throw CertificateException("not this phone's certificate")
                    }

                    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf(own)
                }
            val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(onlyOwn), random) }
            (ctx.socketFactory.createSocket() as SSLSocket).use { s ->
                s.connect(InetSocketAddress("127.0.0.1", PORT), CHECK_MS)
                s.soTimeout = CHECK_MS
                s.startHandshake()
            }
        }.onFailure { Log.w(TAG, "TLS check failed", it) }.isSuccess

    private fun url(socket: ServerSocket): String? {
        if (socket.isClosed) return null
        val ip = wifiAddress() ?: return null
        return (if (secure) "https" else "http") + "://" + ip + ":" + PORT
    }

    private fun wifiAddress(): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val props = cm.activeNetwork?.let(cm::getLinkProperties) ?: return null
        return props.linkAddresses.asSequence().map { it.address }.filterIsInstance<Inet4Address>().firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }?.hostAddress
    }

    private fun tlsServer(): ServerSocket {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (!store.containsAlias(KEY_ALIAS)) {
            val until = Calendar.getInstance().apply { add(Calendar.YEAR, CERT_YEARS) }
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).apply {
                initialize(
                    KeyGenParameterSpec
                        .Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                        .setCertificateSubject(X500Principal("CN=Omalauncher"))
                        .setCertificateSerialNumber(BigInteger.valueOf(random.nextLong() and Long.MAX_VALUE))
                        .setCertificateNotAfter(until.time)
                        .build(),
                )
                generateKeyPair()
            }
        }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, null) }
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, random) }.serverSocketFactory.createServerSocket()
    }

    @WorkerThread
    private fun serve(socket: Socket) {
        socket.soTimeout = READ_MS
        val request = runCatching { read(socket.getInputStream()) }.getOrNull() ?: return
        val response = runCatching { runBlocking { route(request) } }.getOrElse { e -> Log.w(TAG, "browser link ${request.path} failed", e); json(500, error(e.message ?: e.toString())) }
        runCatching {
            socket.getOutputStream().apply {
                write(response.bytes())
                flush()
            }
        }
    }

    private suspend fun route(r: Request): Response {
        if (r.method == "GET" && (r.path == "/" || r.path == "/index.html")) return page()
        if (!r.path.startsWith("/api/")) return json(404, error("not found"))
        if (r.method != "POST" && r.path != "/api/events") return json(405, error("POST"))
        val body = runCatching { Json.parse(r.body.ifBlank { "{}" }) as Obj }.getOrNull()?.fields ?: return json(400, error("a JSON object"))

        fun text(key: String) = (body[key] as? Str)?.v.orEmpty()
        if (r.path == "/api/pair") return pair(text("code"))
        val token = r.headers["x-token"].orEmpty()
        if (token.isEmpty() || token !in tokens()) return json(401, error("pair again"))
        val p = phone()
        return when (r.path) {
            "/api/events" -> events(p, r.query["key"].orEmpty())
            "/api/reply" -> answer(p.act(WHO, listOf("notification", "reply", text("key"), text("text"))))
            "/api/sms" -> answer(p.act(WHO, listOf("sms", "send", text("to"), text("text"))))
            "/api/clip" -> {
                val clip = text("text").take(ComputerLink.MAX_TEXT_BYTES.toInt())
                withContext(Dispatchers.Main) { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", clip)) }
                json(200, "{}")
            }
            else -> json(404, error("not found"))
        }
    }

    private suspend fun pair(given: String): Response {
        if (!attempts.allow(System.currentTimeMillis())) return json(429, error("too many tries; wait a minute"))
        val now = withContext(Dispatchers.Main) { code }
        if (!sameCode(given, now)) return json(403, error("that code isn't the one on the phone"))
        val token = ByteArray(TOKEN_BYTES).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        withContext(Dispatchers.Main) {
            val kept = (tokens().toList() + token).takeLast(MAX_COMPUTERS).toSet()
            prefs.edit { putStringSet(TOKENS, kept) }
            computers = kept.size
            code = freshCode()
        }
        return json(200, Json.write(Obj(mapOf("token" to Str(token))))!!)
    }

    private suspend fun events(
        p: ComputerLink.Phone,
        seen: String,
    ): Response {
        val now = p.read("notifications")
        val notes = p.updates("notifications")?.onStart { now?.let { emit(it) } } ?: flowOf(now ?: Null)
        val (n, c) = withTimeoutOrNull(POLL_MS) { combine(notes, clips) { n, c -> n to c }.first { (n, c) -> ComputerLink.eventKey(n, c) != seen } } ?: (now to clips.value)
        val v = Obj(mapOf("key" to Str(ComputerLink.eventKey(n, c)), "notifications" to (n ?: Null), "clip" to (c?.let(ComputerLink::clipValue) ?: Null)))
        return json(200, Json.write(v)!!)
    }

    private fun answer(a: PhoneBridge.Answer): Response {
        val head = a.text.substringBefore('\n').substringBefore(':')
        return when (head) {
            "ok" -> json(200, "{}")
            "usage" -> json(400, error(a.text.substringAfter(": ")))
            "denied" -> json(403, error(a.text.substringAfter(": ")))
            else -> json(502, error(a.text.substringAfter(": ")))
        }
    }

    private fun page(): Response {
        val html = context.assets.open(PAGE).use { it.readBytes() }
        return Response(200, "text/html; charset=utf-8", html, listOf("Content-Security-Policy" to "default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:"))
    }

    data class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: String,
    )

    class Response(
        val status: Int,
        val type: String,
        val body: ByteArray,
        val extra: List<Pair<String, String>> = emptyList(),
    ) {
        fun bytes(): ByteArray {
            val head =
                buildString {
                    append("HTTP/1.1 ").append(status).append(' ').append(REASONS[status] ?: "Status").append("\r\n")
                    append("Content-Type: ").append(type).append("\r\n")
                    append("Content-Length: ").append(body.size).append("\r\n")
                    append("Cache-Control: no-store\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n")
                    for ((k, v) in extra) append(k).append(": ").append(v).append("\r\n")
                    append("\r\n")
                }
            return head.toByteArray() + body
        }
    }

    class Attempts(
        private val max: Int,
        private val windowMs: Long,
    ) {
        private val times = ArrayDeque<Long>()

        @Synchronized
        fun allow(now: Long): Boolean {
            while (times.isNotEmpty() && now - times.first() > windowMs) times.removeFirst()
            if (times.size >= max) return false
            times.addLast(now)
            return true
        }
    }

    companion object {
        const val PORT = 8123
        private const val TAG = "browser-link"
        private const val PAGE = "browser-link.html"
        private const val CODE = "code"
        private const val TOKENS = "tokens"
        private const val WHO = "your computer: "
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "browser-link"
        private const val CERT_YEARS = 10
        private const val TOKEN_BYTES = 24
        private const val MAX_COMPUTERS = 5
        private const val MAX_TRIES = 5
        private const val TRY_WINDOW_MS = 60_000L
        private const val READ_MS = 30_000
        private const val CHECK_MS = 5_000
        private const val POLL_MS = 25_000L
        private const val MAX_HEAD = 16_384
        private const val MAX_BODY = 300_000
        private val REASONS = mapOf(200 to "OK", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed", 413 to "Too Large", 429 to "Too Many Requests", 500 to "Internal Server Error", 502 to "Bad Gateway")

        fun json(
            status: Int,
            body: String,
        ) = Response(status, "application/json", body.toByteArray())

        fun error(message: String) = Json.write(Obj(mapOf("error" to Str(message))))!!

        fun sameCode(
            given: String,
            code: String,
        ): Boolean {
            val digits = given.filter(Char::isDigit)
            return digits.length == code.length && java.security.MessageDigest.isEqual(digits.toByteArray(), code.toByteArray())
        }

        fun read(input: InputStream): Request? {
            val head = ByteArrayOutputStream()
            var last = 0
            while (true) {
                val b = input.read()
                if (b < 0) return null
                head.write(b)
                last = (last shl 8) or b
                if (last == CRLFCRLF) break
                if (head.size() > MAX_HEAD) return null
            }
            val lines = head.toString(Charsets.UTF_8.name()).split("\r\n")
            val (method, target) = lines.first().split(' ').takeIf { it.size >= 2 } ?: return null
            val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            if (length !in 0..MAX_BODY) return null
            val body = ByteArray(length)
            var got = 0
            while (got < length) {
                val n = input.read(body, got, length - got)
                if (n < 0) return null
                got += n
            }
            val path = target.substringBefore('?')
            val query =
                target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
                    java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
                }
            return Request(method, path, query, headers, String(body, Charsets.UTF_8))
        }

        private const val CRLFCRLF = 0x0d0a0d0a
    }
}
