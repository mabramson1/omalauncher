package dev.omalauncher.page

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.AnyThread
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.hidden.HiddenDoor
import dev.omalauncher.hidden.tasksOn
import dev.omalauncher.hidden.topApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.LocalTime

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class LivePage internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    internal val door: HiddenDoor,
    private val keepLog: (String) -> Unit,
) {
    private data class Size(
        val width: Int,
        val height: Int,
        val dpi: Int,
    )

    private val prefs = prefs(context)
    private val notes = ArrayList<String>()
    private val turn = Mutex()
    private val size = MutableStateFlow<Size?>(null)

    val texture = SurfaceTexture(false)
    private val surface = Surface(texture)

    var wanted by mutableStateOf(prefs.getBoolean(ON, false))
        private set

    var ready by mutableStateOf(false)
        private set

    var connecting by mutableStateOf(false)
        private set

    internal var need by mutableStateOf<HiddenDoor.Need?>(null)
        private set

    var trouble by mutableStateOf<String?>(null)
        private set

    var covered by mutableStateOf(true)
        private set

    var refused by mutableStateOf<ComponentName?>(null)
        private set

    var typing by mutableStateOf(false)
        private set

    var left by mutableIntStateOf(0)
        private set

    private var watching: Job? = null
    private var helper: IPageHelper? = null
    private var display = Display.INVALID_DISPLAY
    private var on: ComponentName? = null
    private var showing = false
    private var connection: Job? = null
    private var triedAt = 0L

    init {
        door.holds = { wanted && helper != null }
        scope.launch {
            PageProvider.helper.collect {
                helper = it
                on = null
                covered = true
                refused = null
                ready = it != null
                note(if (it != null) "the helper is here" else "no helper")
            }
        }
    }

    @AnyThread
    private fun note(text: String) {
        Log.i(TAG, text)
        synchronized(notes) { notes += "${LocalTime.now().withNano(0)}  live page: $text" }
    }

    private fun keepNotes() {
        val new = synchronized(notes) { notes.joinToString("\n").also { notes.clear() } }
        if (new.isNotEmpty()) keepLog(new)
    }

    @MainThread
    fun turnOn() {
        wanted = true
        prefs.edit { putBoolean(ON, true) }
        connect(patient = true)
    }

    @MainThread
    fun turnOff() {
        wanted = false
        prefs.edit { putBoolean(ON, false) }
        connection?.cancel()
        need = null
        trouble = null
        val h = helper
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { h?.end() } }
            door.release()
        }
    }

    @MainThread
    fun atHome() {
        if (!wanted || helper != null || connection?.isActive == true) return
        if (triedAt != 0L && SystemClock.elapsedRealtime() - triedAt < TRY_AGAIN_MS) return
        connect(patient = false)
    }

    private fun connect(patient: Boolean) {
        connection?.cancel()
        trouble = null
        connection =
            scope.launch {
                connecting = true
                try {
                    if (withTimeoutOrNull(COMES_BACK_MS) { PageProvider.helper.filterNotNull().first() } != null) return@launch
                    while (true) {
                        triedAt = SystemClock.elapsedRealtime()
                        try {
                            door.leave(PageHelper.command(context.applicationInfo.sourceDir, context.packageName, Process.myUid()), PageHelper.HELLO)
                            withTimeoutOrNull(HANDED_MS) { PageProvider.helper.filterNotNull().first() } ?: throw IOException("the helper started, but didn't report back")
                            need = null
                            return@launch
                        } catch (e: HiddenDoor.Shut) {
                            note("needs ${e.need}")
                            need = e.need
                            if (!patient) return@launch
                            withTimeoutOrNull(SETUP_MS) { door.wait(e.need) } ?: return@launch
                            need = null
                        }
                    }
                } catch (e: IOException) {
                    note("can't start: $e")
                    trouble = e.message
                } finally {
                    if (connection == null || connection === coroutineContext.job) connecting = false
                    keepNotes()
                }
            }
    }

    @MainThread
    fun sized(
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0) return
        texture.setDefaultBufferSize(width, height)
        size.value = Size(width, height, context.resources.displayMetrics.densityDpi)
        if (showing) on?.let(::show)
    }

    @MainThread
    fun show(app: ComponentName) {
        val h = helper ?: return
        showing = true
        if (app != on) covered = true
        scope.launch {
            turn.withLock {
                if (!showing || helper !== h) return@withLock
                try {
                    val s = size.filterNotNull().first()
                    val from = SystemClock.uptimeMillis()
                    withContext(Dispatchers.IO) { put(h, app, s) }
                    covered = false
                    watchKeyboard(justOpened = true)
                    note("${app.packageName} on display $display in ${SystemClock.uptimeMillis() - from} ms")
                } catch (e: RemoteException) {
                    note("the helper is gone: $e")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    note("can't show ${app.packageName}: $e")
                    refused = app
                }
            }
        }
    }

    private fun fastest(): Float = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).supportedModes.maxOf { it.refreshRate }

    @WorkerThread
    private fun put(
        h: IPageHelper,
        app: ComponentName,
        s: Size,
    ) {
        if (on != null && on != app) h.close()
        val said = h.show(surface, s.width, s.height, s.dpi, fastest())
        display = said.substringBefore(' ').toInt()
        if (' ' in said) note("display $said, ${s.width}x${s.height}")
        if (on == app && comesBack(h, app.packageName)) return
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app)
        val opened = h.run(arrayOf("cmd", "activity", "start", "-W", "--display", "$display", intent.toUri(Intent.URI_INTENT_SCHEME)))
        opened.lines().firstOrNull { "Error" in it || "Exception" in it }?.let { throw IOException(it.trim().take(200)) }
        on = app
    }

    @WorkerThread
    private fun comesBack(
        h: IPageHelper,
        pkg: String,
    ): Boolean {
        repeat(COMES_BACK_LOOKS) {
            val tasks = h.run(TASKS)
            if (topApp(tasks, display) != null) return true
            if (tasksOn(tasks, display).none { it.second == pkg }) return false
            SystemClock.sleep(COMES_BACK_STEP_MS)
        }
        return false
    }

    @MainThread
    fun hide() {
        if (!showing) return
        showing = false
        val loaded = !covered
        watching?.cancel()
        typing = false
        val h = helper ?: return
        takeFocusBack(h)
        keepNotes()
        scope.launch {
            turn.withLock { if (!showing) withContext(Dispatchers.IO) { runCatching { h.hide(loaded) } } }
        }
    }

    @MainThread
    fun touch(event: MotionEvent) {
        runCatching { helper?.touch(event) }
        if (typing) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> watching?.cancel()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> watchKeyboard()
        }
    }

    private fun watchKeyboard(justOpened: Boolean = false) {
        val h = helper ?: return
        watching?.cancel()
        watching =
            scope.launch {
                suspend fun looks() = withContext(Dispatchers.IO) { runCatching { h.typing() }.getOrDefault(false) }
                delay(SETTLES_MS)
                if (!justOpened) leaveIfEmpty(h)
                for (wait in KEYBOARD_COMES_MS) {
                    delay(wait)
                    typing = looks()
                    if (typing) break
                }
                while (typing) {
                    delay(KEYBOARD_LOOK_MS)
                    typing = looks()
                }
                takeFocusBack(h)
                if (justOpened) return@launch
                leaveIfEmpty(h)
                repeat(LATE_LOOKS) {
                    delay(LATE_STEP_MS)
                    leaveIfEmpty(h)
                }
            }
    }

    private fun takeFocusBack(h: IPageHelper) {
        runCatching { h.focus(Display.DEFAULT_DISPLAY) }
    }

    @MainThread
    fun back() {
        val h = helper ?: return
        runCatching { h.key(KeyEvent.KEYCODE_BACK) }
        watchKeyboard()
    }

    private suspend fun leaveIfEmpty(h: IPageHelper) {
        suspend fun empty() = withContext(Dispatchers.IO) { runCatching { h.empty() }.getOrDefault(false) }
        if (!empty()) return
        delay(EMPTY_AGAIN_MS)
        if (!empty() || !showing || covered) return
        covered = true
        left++
    }

    @MainThread
    internal fun givesUp(pkg: String): Boolean {
        val h = helper ?: return false
        if (on?.packageName != pkg) return false
        on = null
        showing = false
        covered = true
        scope.launch {
            turn.withLock {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val task = tasksOn(h.run(TASKS), display).firstOrNull { it.second == pkg }?.first
                        if (task != null) h.run(arrayOf("cmd", "activity", "display", "move-stack", "$task", "${Display.DEFAULT_DISPLAY}"))
                        h.hide(true)
                    }
                }
            }
        }
        return true
    }

    companion object {
        private const val TAG = "live-page"
        private const val ON = "on"
        private val TASKS = arrayOf("cmd", "activity", "stack", "list")
        private const val COMES_BACK_MS = 3_000L
        private const val COMES_BACK_LOOKS = 8
        private const val COMES_BACK_STEP_MS = 100L
        private const val HANDED_MS = 10_000L
        private const val SETUP_MS = 20 * 60_000L
        private const val TRY_AGAIN_MS = 60_000L
        private const val SETTLES_MS = 250L
        private const val EMPTY_AGAIN_MS = 200L
        private const val LATE_LOOKS = 3
        private const val LATE_STEP_MS = 1_000L
        private val KEYBOARD_COMES_MS = longArrayOf(0, 300, 500)
        private const val KEYBOARD_LOOK_MS = 400L

        private fun prefs(context: Context) = context.getSharedPreferences("live-page", Context.MODE_PRIVATE)

        fun wantedIn(context: Context) = prefs(context).getBoolean(ON, false)
    }
}
