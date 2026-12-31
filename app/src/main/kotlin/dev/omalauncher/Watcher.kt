package dev.omalauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.MainThread
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.skydive.Lesson
import dev.omalauncher.skydive.RouteStep
import dev.omalauncher.system.ScreenReader
import dev.omalauncher.ui.Overlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot

internal class Watcher(
    private val service: AccessibilityService,
    private val scope: CoroutineScope,
    private val reader: ScreenReader,
    private val hand: Hand,
    val name: String,
    private val ended: (Watcher) -> Unit,
) {
    interface Hand {
        suspend fun press(
            word: String,
            at: Pair<Float, Float>,
        ): RouteStep?

        suspend fun swipe(
            from: Pair<Float, Float>,
            to: Pair<Float, Float>,
            ms: Long,
        ): RouteStep?
    }

    private val lesson = Lesson(name, SystemClock::uptimeMillis)

    var steps by mutableStateOf(emptyList<RouteStep>())
        private set

    var missed by mutableIntStateOf(0)
        private set

    var over by mutableStateOf(false)
        private set

    private var catches = false

    private var passing = false

    private var clears = false

    private var caught = false

    private var submits = true

    private var touchable = false

    @MainThread
    private fun sort() {
        val on = catches && !passing && !clears && !lesson.over && work != null
        if (on == touchable) return
        touchable = on
        catcher.touchable(on)
    }

    private val catcher = Overlay(service, movable = true, onTouch = ::touch)

    private val todo = Channel<suspend () -> RouteStep?>(Channel.UNLIMITED)

    private var work: Job? = null

    private var laying: Job? = null

    private val homes by lazy {
        val pm = service.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }.toSet() + service.packageName + SYSTEM
    }

    @MainThread
    fun start() {
        catcher.show { Box(Modifier.fillMaxSize()) }
        catcher.touchable(false)
        work =
            scope.launch {
                for (act in todo) {
                    val step = through(act)
                    if (step != null) lesson.did(step) else missed++
                    changed()
                }
            }
        lay()
    }

    private suspend fun through(act: suspend () -> RouteStep?): RouteStep? {
        try {
            for (turn in 1..MOST_TURNS) {
                caught = false
                val step = act()
                if (!caught) return step
                clears = true
                sort()
                delay(turn * CLEARS_MS)
            }
            return null
        } finally {
            clears = false
            sort()
        }
    }

    @MainThread
    private fun changed() {
        steps = lesson.steps
        over = lesson.over
        sort()
        if (lesson.full) finish()
    }

    @MainThread
    fun finish() {
        val w = work ?: return
        work = null
        sort()
        todo.close()
        scope.launch {
            withTimeoutOrNull(DRAIN_MS) { w.join() }
            w.cancel()
            steps = lesson.steps
            stop()
            ended(this@Watcher)
        }
    }

    @MainThread
    fun stop() {
        work?.cancel()
        work = null
        laying?.cancel()
        catcher.destroy()
    }

    @MainThread
    fun lets(through: Boolean): Boolean {
        if (through && !touchable) return false
        passing = through
        sort()
        return true
    }

    @MainThread
    fun heard(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                if (laying?.isActive == true) return
                laying =
                    scope.launch {
                        delay(LAY_MS)
                        lay()
                    }
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> typed(event)
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (event.packageName?.toString() != SYSTEM || event.source?.viewIdResourceName?.endsWith(":id/back") != true) return
                lesson.back()
                changed()
            }
        }
    }

    private fun typed(event: AccessibilityEvent) {
        if (!catches || event.packageName?.toString() in homes) return
        val node = event.source
        if (node?.isFocused == false || !reader.keyboard()) return
        val about = listOfNotNull(node?.viewIdResourceName, node?.hintText, node?.contentDescription, node?.labeledBy?.text, event.contentDescription).joinToString(" ")
        val text = if (node?.isShowingHintText == true) "" else event.text.joinToString("")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.inputMethod?.currentInputEditorInfo?.let { submits = it.imeOptions and EditorInfo.IME_MASK_ACTION !in CLOSES }
        lesson.typed(text, event.isPassword || node != null && hides(node) || Lesson.secret(text, about), node?.hashCode())
        changed()
    }

    private fun hides(n: AccessibilityNodeInfo): Boolean {
        if (n.isPassword) return true
        val kind = n.inputType and InputType.TYPE_MASK_CLASS
        val variation = n.inputType and InputType.TYPE_MASK_VARIATION
        return kind == InputType.TYPE_CLASS_TEXT && variation in PASSWORDS || kind == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    @MainThread
    private fun lay() {
        val app: ScreenApp? = reader.appWindow()?.let { reader.app(it.second) }
        val room = reader.room()
        lesson.keyboard(reader.keyboard(), submits)
        if (app != null) lesson.inFront(app.pkg, names.getOrPut(app.pkg) { opens(app) }, home = app.pkg in homes)
        catcher.cover(room)
        catches = app != null && app.pkg !in homes
        changed()
    }

    private val names = HashMap<String, String>()

    private fun opens(app: ScreenApp): String {
        val pm = service.packageManager
        val all = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        val name = all.firstOrNull { it.first == app.pkg }?.second ?: return app.label
        return if (all.count { it.second.equals(name, ignoreCase = true) } == 1) name else app.pkg
    }

    private var down: Triple<Float, Float, Long>? = null
    private var far = false
    private var many = false
    private var holding: Job? = null

    @MainThread
    private fun touch(event: MotionEvent): Boolean {
        if ((passing || clears) && event.deviceId <= 0) {
            caught = true
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                far = false
                many = false
                down = Triple(event.rawX, event.rawY, event.eventTime)
                val at = part(event.rawX, event.rawY)
                holding =
                    scope.launch {
                        delay(ViewConfiguration.getLongPressTimeout().toLong())
                        down = null
                        todo.trySend { hand.press("hold", at) }
                    }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                many = true
                holding?.cancel()
            }
            MotionEvent.ACTION_MOVE -> {
                val from = down ?: return true
                if (slid(from, event)) {
                    far = true
                    holding?.cancel()
                }
            }
            MotionEvent.ACTION_UP -> {
                holding?.cancel()
                val from = down ?: return true
                down = null
                if (many) {
                    missed++
                    return true
                }
                far = far || slid(from, event)
                val began = part(from.first, from.second)
                val at = part(event.rawX, event.rawY)
                val ms = event.eventTime - from.third
                if (far) todo.trySend { hand.swipe(began, at, ms) } else todo.trySend { hand.press("tap", at) }
            }
            MotionEvent.ACTION_CANCEL -> {
                holding?.cancel()
                val from = down ?: return true
                down = null
                val edge = service.resources.displayMetrics.density * EDGE_DP
                if (from.first < edge || from.first > reader.display().x - edge) {
                    lesson.back()
                    changed()
                }
            }
        }
        return true
    }

    private fun slid(
        from: Triple<Float, Float, Long>,
        to: MotionEvent,
    ) = hypot(to.rawX - from.first, to.rawY - from.second) > ViewConfiguration.get(service).scaledTouchSlop

    private fun part(
        x: Float,
        y: Float,
    ): Pair<Float, Float> = reader.display().let { x / it.x to y / it.y }

    val endsAtSecret get() = lesson.over

    private companion object {
        const val SYSTEM = "com.android.systemui"
        const val LAY_MS = 120L
        const val MOST_TURNS = 4
        const val CLEARS_MS = 150L
        const val DRAIN_MS = 3_000L
        const val EDGE_DP = 40
        val CLOSES = setOf(EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_NONE)
        val PASSWORDS = setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
    }
}
