package dev.omalauncher.llm

import android.app.DownloadManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.upgrade.Versioned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

sealed interface ModelState {
    data object Absent : ModelState

    data class Downloading(
        val done: Long,
        val total: Long,
        val waiting: Boolean,
    ) : ModelState

    data class Verifying(
        val done: Long,
        val total: Long,
    ) : ModelState

    data class Damaged(
        val files: Int,
    ) : ModelState

    data object Downloaded : ModelState

    data object Checking : ModelState

    data class Ready(
        val tokensPerSecond: Double,
    ) : ModelState

    data class Failed(
        val reason: String,
    ) : ModelState
}

data class CheckResult(
    val ok: Boolean,
    val detail: String,
    val tokensPerSecond: Double,
)

@MainThread
class LocalModel(
    private val context: Context,
    private val style: StyleStore,
    private val scope: CoroutineScope,
) {
    val catalog: List<LocalModelSpec> by lazy { LocalModels.parse(context.assets.open(LocalModels.ASSET).use { String(it.readBytes()) }) }
    val states = mutableStateMapOf<String, ModelState>()
    val inBuild: Boolean get() = TensorFoldNative.inBuild

    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val stateFile = File(File(context.filesDir, LlmConfig.DIR), "state.json")
    private val configFile = LlmConfig.file(context)
    private var watching: Job? = null
    private var bound = false

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) = Unit

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }

    val key: String
        @WorkerThread get() = config().key

    val activeId: String? get() = LauncherStyle.style[Style.LOCAL_MODEL].takeIf { it != Style.LOCAL_MODEL_OFF }

    val active: LocalModelSpec? get() = activeId?.let { id -> catalog.firstOrNull { it.id == id } }

    fun start() {
        scope.launch {
            snapshotFlow { LauncherStyle.style[Style.LOCAL_MODEL] }.collect { apply() }
        }
    }

    @WorkerThread
    fun serving(): LlmConfig? = LlmConfig.read(configFile)?.takeIf { it.model != null && it.dir != null }

    fun dir(spec: LocalModelSpec): File? = context.getExternalFilesDir(null)?.let { File(it, "models/${spec.id}") }

    private fun config(): LlmConfig =
        LlmConfig.read(configFile) ?: LlmConfig(newKey(), null, null).also { LlmConfig.write(configFile, it) }

    private fun newKey(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return "oma-" + bytes.joinToString("") { "%02x".format(it) }
    }

    private suspend fun apply() {
        val spec = active
        val ready =
            withContext(Dispatchers.IO) {
                val ready = spec?.let { checks()[it.id]?.ok == true && dir(it)?.let { d -> LocalModels.missing(d, it).isEmpty() } == true } == true
                val current = config()
                val wanted = LlmConfig(current.key, spec?.takeIf { ready }?.id, spec?.takeIf { ready }?.let { dir(it)?.absolutePath })
                if (wanted != current) LlmConfig.write(configFile, wanted)
                ready
            }
        if (ready) bind() else unbind()
    }

    private fun bind() {
        if (bound) return
        bound = context.bindService(Intent(context, LlmService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    private fun unbind() {
        if (!bound) return
        context.unbindService(connection)
        bound = false
    }

    fun turnOn(spec: LocalModelSpec) = style.update { it.with(Style.LOCAL_MODEL, spec.id) }

    fun turnOff() = style.update { it.with(Style.LOCAL_MODEL, Style.LOCAL_MODEL_OFF) }

    fun refresh() {
        scope.launch {
            val now = withContext(Dispatchers.IO) { catalog.associate { it.id to stateOf(it) } }
            states.putAll(now)
        }
    }

    private fun stateOf(spec: LocalModelSpec): ModelState {
        val dir = dir(spec) ?: return ModelState.Absent
        val running = runningDownloads(spec)
        if (running.isNotEmpty()) return ModelState.Downloading(LocalModels.downloadedBytes(dir, spec), spec.bytes, running.all { it.waiting })
        val missing = LocalModels.missing(dir, spec)
        if (missing.size == spec.files.size) return ModelState.Absent
        if (missing.isNotEmpty()) return ModelState.Damaged(missing.size)
        if (spec.id !in verified()) return ModelState.Damaged(0)
        val check = checks()[spec.id] ?: return ModelState.Downloaded
        return if (check.ok) ModelState.Ready(check.tokensPerSecond) else ModelState.Failed(check.detail)
    }

    fun watch() {
        if (watching?.isActive == true) return
        watching =
            scope.launch {
                while (isActive) {
                    val before = states.toMap()
                    withContext(Dispatchers.IO) { catalog.associate { it.id to stateOf(it) } }.forEach { (id, s) -> if (before[id] !is ModelState.Verifying && before[id] !is ModelState.Checking) states[id] = s }
                    for (spec in catalog) {
                        if (before[spec.id] is ModelState.Downloading && states[spec.id] == ModelState.Damaged(0)) verify(spec)
                    }
                    delay(1000)
                }
            }
    }

    fun stopWatching() {
        watching?.cancel()
        watching = null
    }

    fun download(
        spec: LocalModelSpec,
        wifiOnly: Boolean,
    ) {
        val dir = dir(spec) ?: return
        dir.mkdirs()
        forget(spec.id)
        val already = runningDownloads(spec).map { it.title }.toSet()
        for (file in LocalModels.missing(dir, spec)) {
            val title = "${spec.name}: ${file.path}"
            if (title in already) continue
            val target = File(dir, file.path)
            target.parentFile?.mkdirs()
            target.delete()
            val request =
                DownloadManager
                    .Request(Uri.parse(spec.url(file)))
                    .setTitle(title)
                    .setDescription(tag(spec))
                    .setDestinationInExternalFilesDir(context, null, "models/${spec.id}/${file.path}")
                    .setAllowedOverMetered(!wifiOnly)
                    .setAllowedOverRoaming(false)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            downloads.enqueue(request)
        }
        states[spec.id] = ModelState.Downloading(LocalModels.downloadedBytes(dir, spec), spec.bytes, false)
        watch()
    }

    fun cancel(spec: LocalModelSpec) {
        val ids = runningDownloadIds(spec)
        if (ids.isNotEmpty()) downloads.remove(*ids.toLongArray())
        refresh()
    }

    private fun runningDownloadIds(spec: LocalModelSpec): List<Long> = runningDownloads(spec).map { it.id }

    private fun tag(spec: LocalModelSpec) = "omalauncher-model:${spec.id}"

    private class Running(
        val id: Long,
        val title: String,
        val waiting: Boolean,
    )

    private fun runningDownloads(spec: LocalModelSpec): List<Running> {
        val tag = tag(spec)
        val q = DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_PENDING or DownloadManager.STATUS_PAUSED)
        return downloads.query(q)?.use { c ->
            val out = mutableListOf<Running>()
            val idCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val titleCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            val descriptionCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_DESCRIPTION)
            val statusCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val reasonCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
            while (c.moveToNext()) {
                if (c.getString(descriptionCol) != tag) continue
                val waiting = c.getInt(statusCol) == DownloadManager.STATUS_PAUSED && c.getInt(reasonCol) == DownloadManager.PAUSED_QUEUED_FOR_WIFI
                out += Running(c.getLong(idCol), c.getString(titleCol).orEmpty(), waiting)
            }
            out
        }.orEmpty()
    }

    fun verify(spec: LocalModelSpec) {
        val dir = dir(spec) ?: return
        states[spec.id] = ModelState.Verifying(0, spec.bytes)
        scope.launch {
            val damaged = withContext(Dispatchers.IO) { LocalModels.damaged(dir, spec) { done, total -> scope.launch { states[spec.id] = ModelState.Verifying(done, total) } } }
            withContext(Dispatchers.IO) {
                damaged.forEach { File(dir, it.path).delete() }
                if (damaged.isEmpty()) saveVerified(spec.id, true)
            }
            states[spec.id] = if (damaged.isEmpty()) ModelState.Downloaded else ModelState.Damaged(damaged.size)
            if (damaged.isEmpty()) check(spec)
        }
    }

    fun delete(spec: LocalModelSpec) {
        cancel(spec)
        if (activeId == spec.id) turnOff()
        forget(spec.id)
        scope.launch {
            withContext(Dispatchers.IO) { dir(spec)?.deleteRecursively() }
            refresh()
        }
    }

    fun check(spec: LocalModelSpec) {
        val dir = dir(spec) ?: return
        states[spec.id] = ModelState.Checking
        scope.launch {
            withContext(Dispatchers.IO) { LlmConfig.write(configFile, LlmConfig(config().key, spec.id, dir.absolutePath)) }
            bind()
            val result = withContext(Dispatchers.IO) { selfCheck(spec) }
            saveCheck(spec.id, result)
            states[spec.id] = if (result.ok) ModelState.Ready(result.tokensPerSecond) else ModelState.Failed(result.detail)
            if (result.ok && activeId == null) turnOn(spec) else apply()
        }
    }

    @WorkerThread
    private fun selfCheck(spec: LocalModelSpec): CheckResult {
        if (!inBuild) return CheckResult(false, "this build has no TensorFold engine", 0.0)
        return try {
            waitForServer()
            var answered = ""
            for ((question, expected) in CHECKS) {
                val reply = chatBlocking(JSONArray().put(JSONObject().put("role", "user").put("content", question)), 32, spec.id)
                answered = reply.trim()
                if (!reply.contains(expected, ignoreCase = true)) return CheckResult(false, "asked \"$question\", it answered \"${answered.take(80)}\": the GPU gives wrong results with this engine", 0.0)
            }
            val started = System.nanoTime()
            val story = chatBlocking(JSONArray().put(JSONObject().put("role", "user").put("content", SPEED_PROMPT)), 160, spec.id)
            val seconds = (System.nanoTime() - started) / 1e9
            CheckResult(true, "ok", story.toByteArray().size / 4.0 / seconds.coerceAtLeast(0.1))
        } catch (e: IOException) {
            CheckResult(false, e.message ?: e.toString(), 0.0)
        }
    }

    @WorkerThread
    private fun waitForServer() {
        repeat(40) {
            try {
                val c = URL("$BASE/models").openConnection() as HttpURLConnection
                c.connectTimeout = 1000
                c.setRequestProperty("Authorization", "Bearer $key")
                if (c.responseCode == 200) return
            } catch (_: IOException) {
            }
            Thread.sleep(500)
        }
        throw IOException("the local model's process didn't start")
    }

    @WorkerThread
    private fun chatBlocking(
        messages: JSONArray,
        maxTokens: Int,
        model: String,
    ): String {
        val c = URL("$BASE/chat/completions").openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 300_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Authorization", "Bearer $key")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(JSONObject().put("model", model).put("messages", messages).put("max_tokens", maxTokens).toString().toByteArray()) }
        val code = c.responseCode
        val body = (if (code == 200) c.inputStream else c.errorStream)?.use { String(it.readBytes()) }.orEmpty()
        if (code != 200) throw IOException(runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault("HTTP $code"))
        return JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    suspend fun chat(
        messages: JSONArray,
        maxTokens: Int,
    ): String {
        val spec = active ?: throw IOException("no local model is on")
        return withContext(Dispatchers.IO) { chatBlocking(messages, maxTokens, spec.id) }
    }

    suspend fun scrub(text: String): String? =
        try {
            val found = LocalScrub.parse(chat(LocalScrub.messages(text), LocalScrub.MAX_TOKENS)) ?: throw IOException("its answer wasn't a list")
            LocalScrub.apply(text, found).first
        } catch (e: IOException) {
            Log.w(TAG, "local scrub failed", e)
            null
        }

    private fun state(): JSONObject = Versioned.readFile(stateFile, STATE_VERSION) ?: JSONObject()

    private fun saveState(change: (JSONObject) -> Unit) {
        val s = state()
        change(s)
        stateFile.parentFile?.mkdirs()
        Versioned.writeFile(stateFile, STATE_VERSION, s)
    }

    private fun verified(): Set<String> = state().optJSONArray("verified")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()

    private fun saveVerified(
        id: String,
        ok: Boolean,
    ) = saveState { s -> s.put("verified", JSONArray((verified() - id + listOfNotNull(id.takeIf { ok })).sorted())) }

    private fun checks(): Map<String, CheckResult> {
        val o = state().optJSONObject("checks") ?: return emptyMap()
        return o.keys().asSequence().associateWith { id -> o.getJSONObject(id).let { CheckResult(it.getBoolean("ok"), it.getString("detail"), it.optDouble("tps", 0.0)) } }
    }

    private fun saveCheck(
        id: String,
        r: CheckResult,
    ) = saveState { s ->
        val o = s.optJSONObject("checks") ?: JSONObject()
        o.put(id, JSONObject().put("ok", r.ok).put("detail", r.detail).put("tps", r.tokensPerSecond))
        s.put("checks", o)
    }

    private fun forget(id: String) =
        saveState { s ->
            s.put("verified", JSONArray((verified() - id).sorted()))
            s.optJSONObject("checks")?.remove(id)
        }

    companion object {
        private const val TAG = "LocalModel"
        private const val STATE_VERSION = 1
        const val BASE = "http://127.0.0.1:${LlmConfig.PORT}/v1"
        private const val SPEED_PROMPT = "Write a short paragraph about the sea."
        private val CHECKS =
            listOf(
                "What is the capital of France? Answer with one word." to "Paris",
                "What is 7 times 8? Answer with just the number." to "56",
            )
    }
}
