package dev.omalauncher.llm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.system.Os
import android.util.Log
import dev.omalauncher.upgrade.Versioned
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class LlmConfig(
    val key: String,
    val model: String?,
    val dir: String?,
) {
    fun json(): JSONObject = JSONObject().put("key", key).put("model", model ?: JSONObject.NULL).put("dir", dir ?: JSONObject.NULL)

    companion object {
        const val VERSION = 1
        const val PORT = 11435
        const val DIR = "llm"

        fun file(context: Context) = File(File(context.filesDir, DIR), "config.json")

        fun read(file: File): LlmConfig? =
            Versioned.readFile(file, VERSION)?.let {
                val key = it.optString("key")
                if (key.isEmpty()) null else LlmConfig(key, it.optString("model").takeIf { m -> m.isNotEmpty() && m != "null" }, it.optString("dir").takeIf { d -> d.isNotEmpty() && d != "null" })
            }

        fun write(
            file: File,
            config: LlmConfig,
        ) {
            file.parentFile?.mkdirs()
            Versioned.writeFile(file, VERSION, config.json())
        }
    }
}

class TensorFoldEngine(
    private val dir: () -> String?,
) : ChatEngine {
    private var envSet = false

    @Volatile var used = false
        private set

    override fun generate(
        messages: JSONArray,
        maxTokens: Int,
        onText: (String) -> Boolean,
    ): String {
        val model = dir() ?: throw EngineFailure("no model folder")
        if (!TensorFoldNative.inBuild) throw EngineFailure("this build has no TensorFold engine")
        if (!envSet) {
            Os.setenv("TF_VK_MAX_CTX", CONTEXT.toString(), true)
            envSet = true
        }
        Os.setenv("TF_VK_CHAT_MAX_TOKENS", maxTokens.toString(), true)
        used = true
        var sent = 0
        var text = ""
        val cancelled = AtomicBoolean(false)
        val rc =
            TensorFoldNative.generate(model, messages.toString().toByteArray()) { bytes ->
                val end = LlmHttp.completeUtf8(bytes)
                if (end <= sent || cancelled.get()) return@generate
                text = String(bytes, 0, end, Charsets.UTF_8)
                val delta = String(bytes, sent, end - sent, Charsets.UTF_8)
                sent = end
                if (!onText(delta)) {
                    cancelled.set(true)
                    TensorFoldNative.stop()
                }
            }
        return when {
            rc == 0 || cancelled.get() -> text
            rc == TensorFoldNative.VK_UNAVAILABLE -> throw EngineFailure("the phone's GPU couldn't open the engine (Vulkan)")
            rc == TensorFoldNative.NOT_IN_BUILD -> throw EngineFailure("this build has no TensorFold engine")
            else -> throw EngineFailure("the engine stopped with code $rc${text.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}")
        }
    }

    companion object {
        const val CONTEXT = 4096
    }
}

class LlmService : Service() {
    private lateinit var server: LlmServer
    private val engine = TensorFoldEngine { config()?.dir }
    private val idle = Executors.newSingleThreadScheduledExecutor()

    @Volatile private var lastActivity = System.currentTimeMillis()

    @Volatile private var config: Pair<Long, LlmConfig?> = 0L to null

    private fun config(): LlmConfig? {
        val file = LlmConfig.file(this)
        val modified = file.lastModified()
        if (modified != config.first) config = modified to LlmConfig.read(file)
        return config.second
    }

    override fun onCreate() {
        super.onCreate()
        server =
            LlmServer(
                LlmConfig.PORT,
                key = { config()?.key ?: "" },
                model = { config()?.let { c -> c.model?.takeIf { c.dir != null } } },
                engine = engine,
                onActivity = { lastActivity = System.currentTimeMillis() },
            )
        try {
            server.start()
        } catch (e: Exception) {
            Log.e(TAG, "couldn't listen on ${LlmConfig.PORT}", e)
        }
        idle.scheduleWithFixedDelay({
            if (engine.used && System.currentTimeMillis() - lastActivity > IDLE_MS) {
                Log.i(TAG, "idle for ${IDLE_MS / 60_000} minutes: ending the process to give the model's memory back")
                server.stop()
                Process.killProcess(Process.myPid())
            }
        }, 1, 1, TimeUnit.MINUTES)
    }

    override fun onBind(intent: Intent?): IBinder = Binder()

    override fun onDestroy() {
        server.stop()
        idle.shutdownNow()
        super.onDestroy()
        Process.killProcess(Process.myPid())
    }

    companion object {
        private const val TAG = "LlmService"
        private const val IDLE_MS = 15 * 60_000L
    }
}
