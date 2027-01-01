package dev.omalauncher.page

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.RemoteException
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.hidden.tasksOn
import dev.omalauncher.hidden.topApp
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

internal fun boxRate(
    choice: String,
    fastest: Float,
): Float = choice.toFloatOrNull()?.coerceAtMost(fastest) ?: fastest

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class LiveScreen internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val apps: LiveApps,
    private val place: Int,
    keyboardInside: Boolean,
) {
    private data class Size(
        val width: Int,
        val height: Int,
        val dpi: Int,
    )

    private val turn = Mutex()
    private val size = MutableStateFlow<Size?>(null)

    val texture = SurfaceTexture(false)
    private val surface = Surface(texture)

    var covered by mutableStateOf(true)
        private set

    var refused by mutableStateOf<ComponentName?>(null)
        private set

    var left by mutableIntStateOf(0)
        private set

    var tappedAt by mutableFloatStateOf(0f)
        private set

    @Volatile internal var display = Display.INVALID_DISPLAY
        private set

    internal var keyboardInside = keyboardInside
        private set

    internal var camera: ((longest: Int) -> Bitmap?)? = null

    private val pace = LookPace()
    private var picturing: Job? = null
    private var look: Bitmap? = null

    private var watching: Job? = null

    @Volatile private var on: ComponentName? = null
    private var wants: ComponentName? = null
    private var showing = false
    private var closed = false
    private var zoom = 1.0
    private var scale = 1f

    @Volatile private var link: String? = null

    @Volatile private var followsLink = false

    internal val keeps get() = (on ?: wants)?.packageName

    private var typing: Boolean
        get() = apps.typingIn === this
        set(yes) {
            if (yes) apps.typingIn = this else if (apps.typingIn === this) apps.typingIn = null
        }

    @MainThread
    internal fun startsAgain() {
        if (!covered) on?.let(::keepLook)
        on = null
        display = Display.INVALID_DISPLAY
        refused = null
        covered = true
        typing = false
        if (showing) wants?.let(::show)
    }

    @MainThread
    fun sized(
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0) return
        val metrics = context.resources.displayMetrics
        scale = shrunk(width, height, metrics.widthPixels * metrics.heightPixels * 3 / 2)
        val across = (width * scale).roundToInt()
        val down = (height * scale).roundToInt()
        texture.setDefaultBufferSize(across, down)
        resized(across, down)
    }

    @MainThread
    fun zoomed(by: Double) {
        if (by == zoom) return
        zoom = by
        size.value?.let { resized(it.width, it.height) }
    }

    @MainThread
    internal fun typesInside(yes: Boolean) {
        if (keyboardInside == yes) return
        stopTyping()
        keyboardInside = yes
        if (showing) on?.let(::show)
    }

    @MainThread
    internal fun picture(longest: Int): Bitmap? = if (covered) null else camera?.invoke(longest)?.takeUnless(Bitmap::showsNothing)

    @MainThread
    internal fun drawn() {
        if (covered || camera == null) return
        val wait = pace.drawn(SystemClock.uptimeMillis()) ?: return
        picturing =
            scope.launch {
                delay(wait)
                pace.taken(SystemClock.uptimeMillis())
                takeLook()
            }
    }

    private fun takeLook() {
        picture(LOOK_EDGE)?.let { look = it }
    }

    private fun keepLook(app: ComponentName) {
        takeLook()
        picturing?.cancel()
        pace.again()
        look?.let { apps.looks.keep(app.packageName, it) }
        look = null
    }

    @MainThread
    fun startsOn(address: String?) {
        if (address == link) return
        val changed = link != null || on != null
        link = address
        if (!changed) return
        followsLink = address != null
        if (showing) on?.let(::show)
    }

    private fun resized(
        width: Int,
        height: Int,
    ) {
        val now = Size(width, height, fittingDensity(width, (context.resources.displayMetrics.densityDpi * scale).roundToInt(), zoom))
        if (now == size.value) return
        size.value = now
        if (showing) on?.let(::show)
    }

    @MainThread
    fun show(app: ComponentName) {
        val before = wants
        if (before != null && before.packageName != app.packageName) handBack(before)
        wants = app
        showing = true
        if (app != on) covered = true
        val h = apps.helper ?: return
        apps.places.show(app.packageName, this)?.losesApp()
        scope.launch {
            size.filterNotNull().first()
            inTurn(app.packageName) {
                val s = size.value ?: return@inTurn
                if (!showing || closed || wants != app || apps.helper !== h) return@inTurn
                try {
                    val from = SystemClock.uptimeMillis()
                    withContext(Dispatchers.IO) { put(h, app, s) }
                    if (!apps.places.holds(app.packageName, this@LiveScreen)) return@inTurn
                    on = app
                    if (!showing) return@inTurn
                    covered = false
                    watchKeyboard(justOpened = true)
                    apps.note("${app.packageName} on display $display in ${SystemClock.uptimeMillis() - from} ms")
                } catch (e: RemoteException) {
                    apps.note("the helper is gone: $e")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    apps.note("can't show ${app.packageName}: $e")
                    refused = app
                }
            }
        }
    }

    private suspend fun inTurn(
        pkg: String,
        work: suspend () -> Unit,
    ) = turn.withLock { apps.moving(pkg).withLock { work() } }

    private fun fastest(): Float = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).supportedModes.maxOf { it.refreshRate }

    @MainThread
    internal fun startsOver() {
        val h = apps.helper ?: return
        scope.launch {
            turn.withLock { withContext(Dispatchers.IO) { runCatching { h.close(place) } } }
            startsAgain()
        }
    }

    @WorkerThread
    private fun put(
        h: IPageHelper,
        app: ComponentName,
        s: Size,
    ) {
        if (on != null && on != app) {
            h.close(place)
            on = null
        }
        val said = h.show(place, surface, s.width, s.height, s.dpi, boxRate(LauncherStyle.tuned[Style.BOX_RATE], fastest()), keyboardInside)
        display = said.substringBefore(' ').toInt()
        if (' ' in said) apps.note("display $said, ${s.width}x${s.height} at ${s.dpi}")
        val follows = followsLink
        if (on == app && !follows && comesBack(h, app.packageName)) return
        val wasRunning = bringFromAnotherPlace(h, app.packageName)
        val address = link
        if (address != null && (follows || !wasRunning)) {
            followsLink = false
            val refusal = open(h, linkInto(app.packageName, address))
            if (refusal == null) return
            apps.note("${app.packageName} doesn't open its link: $refusal")
        }
        open(h, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app))?.let { throw IOException(it) }
    }

    @WorkerThread
    private fun open(
        h: IPageHelper,
        intent: Intent,
    ): String? = startRefusal(h.run(arrayOf("cmd", "activity", "start", "-W", "--display", "$display", intent.toUri(Intent.URI_INTENT_SCHEME))))

    @WorkerThread
    private fun bringFromAnotherPlace(
        h: IPageHelper,
        pkg: String,
    ): Boolean {
        val others = apps.displaysBut(this).ifEmpty { return false }
        val tasks = h.run(TASKS)
        val task = others.firstNotNullOfOrNull { other -> tasksOn(tasks, other).firstOrNull { it.second == pkg }?.first } ?: return false
        h.run(arrayOf("cmd", "activity", "display", "move-stack", "$task", "$display"))
        return true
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
    private fun losesApp() {
        if (!covered) on?.let(::keepLook)
        on = null
        covered = true
        watching?.cancel()
        typing = false
    }

    private fun handBack(app: ComponentName) {
        apps.places.hide(app.packageName, this)?.let { next -> next.wants?.let(next::show) }
    }

    @MainThread
    fun hide() {
        if (!showing) return
        showing = false
        val loaded = !covered
        if (loaded) on?.let(::keepLook)
        watching?.cancel()
        typing = false
        wants?.let(::handBack)
        val h = apps.helper ?: return
        takeFocusBack(h)
        apps.keepNotes()
        scope.launch {
            turn.withLock { if (!showing && !closed) withContext(Dispatchers.IO) { runCatching { h.hide(place, loaded) } } }
        }
    }

    @MainThread
    internal fun close() {
        if (closed) return
        hide()
        closed = true
        val h = apps.helper
        scope.launch {
            turn.withLock { withContext(Dispatchers.IO) { runCatching { h?.close(place) } } }
            surface.release()
        }
    }

    @MainThread
    fun touch(event: MotionEvent) {
        val h = apps.helper ?: return
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !typing) tappedAt = event.y
        if (scale != 1f) event.transform(Matrix().apply { setScale(scale, scale) })
        runCatching { h.touch(place, event) }
        if (typing) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> watching?.cancel()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> watchKeyboard()
        }
    }

    @MainThread
    fun tap(
        x: Float,
        y: Float,
    ) {
        val at = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(at, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            touch(event)
            event.recycle()
        }
    }

    private fun watchKeyboard(justOpened: Boolean = false) {
        val h = apps.helper ?: return
        watching?.cancel()
        watching =
            scope.launch {
                suspend fun looks() = withContext(Dispatchers.IO) { runCatching { h.typing(place) }.getOrDefault(false) }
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
    fun stopTyping() {
        if (!typing) return
        typing = false
        watching?.cancel()
        apps.helper?.let(::takeFocusBack)
    }

    @MainThread
    fun back() {
        val h = apps.helper ?: return
        runCatching { h.key(place, KeyEvent.KEYCODE_BACK) }
        watchKeyboard()
    }

    private suspend fun leaveIfEmpty(h: IPageHelper) {
        suspend fun empty() = withContext(Dispatchers.IO) { runCatching { h.empty(place) }.getOrDefault(false) }
        if (!empty()) return
        delay(EMPTY_AGAIN_MS)
        if (!empty() || !showing || covered) return
        covered = true
        left++
    }

    @MainThread
    internal fun givesUp(pkg: String): Boolean {
        val h = apps.helper ?: return false
        if (on?.packageName != pkg) return false
        apps.places.leaves(pkg)
        losesApp()
        showing = false
        scope.launch {
            inTurn(pkg) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val task = tasksOn(h.run(TASKS), display).firstOrNull { it.second == pkg }?.first
                        if (task != null) h.run(arrayOf("cmd", "activity", "display", "move-stack", "$task", "${Display.DEFAULT_DISPLAY}"))
                        h.hide(place, true)
                    }
                }
            }
        }
        return true
    }

    private companion object {
        val TASKS = arrayOf("cmd", "activity", "stack", "list")
        const val LOOK_EDGE = 1_200
        const val COMES_BACK_LOOKS = 8
        const val COMES_BACK_STEP_MS = 100L
        const val SETTLES_MS = 250L
        const val EMPTY_AGAIN_MS = 200L
        const val LATE_LOOKS = 3
        const val LATE_STEP_MS = 1_000L
        val KEYBOARD_COMES_MS = longArrayOf(0, 300, 500)
        const val KEYBOARD_LOOK_MS = 400L
    }
}
