package dev.omalauncher.system

import android.accessibilityservice.AccessibilityService
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.MainThread
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenRange
import dev.omalauncher.linux.ScreenView
import kotlinx.coroutines.delay

internal class ScreenReader(
    private val service: AccessibilityService,
    private val elsewhere: Elsewhere? = null,
) {
    private val ids = NodeIds<Any>(MAX_KNOWN)

    @Volatile private var words = emptyMap<Int, Written>()

    private class Written(
        val x: Int,
        val y: Int,
        val pkg: String,
    )

    private val windows get() = runCatching { if (elsewhere != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) service.windowsOnAllDisplays[elsewhere.id] else service.windows }.getOrNull().orEmpty()

    private var sortedAt = 0L

    @MainThread
    fun owns(event: AccessibilityEvent): Boolean {
        val id = event.windowId
        val now = SystemClock.uptimeMillis()
        if (id !in apps && id !in overlays && id !in others && now - sortedAt > SORT_MS) {
            sortedAt = now
            sortWindows()
            if (id !in apps && id !in overlays) others = (others + id).toList().takeLast(MAX_OTHERS).toSet()
        }
        return id in apps || id in overlays
    }

    private var others = emptySet<Int>()

    fun showsApp(): Boolean = windows.any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

    private var overlays = emptySet<Int>()

    private var apps = emptySet<Int>()

    @MainThread
    fun inAnOverlay(event: AccessibilityEvent): Boolean {
        val id = event.windowId
        val before = overlays
        val mine = event.packageName?.toString() == service.packageName
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED || (mine && id !in overlays && id !in apps)) sortWindows()
        return id in before || id in overlays || (mine && id !in apps)
    }

    private fun sortWindows() {
        val now = windows
        overlays = now.filter { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }.map { it.id }.toSet()
        apps = now.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.map { it.id }.toSet()
    }

    private fun place(): Rect? = appWindow()?.first?.let { window -> Rect().also { window.getBoundsInScreen(it) } }

    private fun onDisplay(at: Rect): Boolean {
        val display = display()
        return at.left >= 0 && at.top >= 0 && at.right <= display.x && at.bottom <= display.y
    }

    @Suppress("DEPRECATION")
    fun display(): Point = elsewhere?.let { Point(it.width, it.height) } ?: Point().also { service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it) }

    fun keyboard(): Boolean = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    fun keyboardArea(): Rect? =
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { w ->
            val whole = Rect().also(w::getBoundsInScreen)
            val seen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Region().also(w::getRegionInScreen).bounds else whole
            (if (seen.isEmpty) whole else seen).takeUnless { it.isEmpty }
        }

    fun room(): Rect {
        val display = display()
        val free = Rect(0, 0, display.x, display.y)
        for (w in windows) {
            val r = Rect().also(w::getBoundsInScreen)
            if (r.isEmpty || r.width() < display.x / 2) continue
            if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                free.bottom = minOf(free.bottom, r.top)
            } else if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && r.height() < display.y / BAR) {
                if (r.top <= 0) free.top = maxOf(free.top, r.bottom)
                if (r.bottom >= display.y) free.bottom = minOf(free.bottom, r.top)
            }
        }
        return free
    }

    suspend fun still() {
        var at = place()
        repeat(STILL_TRIES) {
            delay(STILL_MS)
            val now = place()
            if (now != null && now == at && onDisplay(now)) return
            at = now
        }
    }

    fun appWindow(): Pair<AccessibilityWindowInfo, AccessibilityNodeInfo>? {
        val shown = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION || it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        val order = shown.filter { it.isActive } + shown.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }
        return order.firstNotNullOfOrNull { w -> w.root?.let { w to it } }
    }

    fun hidden(): String? = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive && it.root == null }?.let { it.title?.toString().orEmpty() }

    fun app(node: AccessibilityNodeInfo?): ScreenApp? {
        val pkg = node?.packageName?.toString() ?: return null
        return app(pkg) { node.window?.title?.toString()?.takeIf { it.isNotBlank() } }
    }

    fun app(
        pkg: String,
        title: () -> String? = { null },
    ): ScreenApp {
        val pm = service.packageManager
        return ScreenApp(pkg, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() ?: title() ?: pkg)
    }

    @Volatile private var blank: String? = null

    suspend fun read(): ScreenView? {
        var view = readOnce()
        var tries = 0
        while (view?.nodes?.isEmpty() == true && view.app.pkg != blank && tries++ < TRIES) {
            delay(AGAIN_MS)
            view = readOnce()
        }
        blank = view?.takeIf { it.nodes.isEmpty() }?.app?.pkg
        return view
    }

    private suspend fun readOnce(): ScreenView? {
        still()
        val (_, root) = appWindow() ?: return null
        val nodes = ArrayList<Listed>()
        val pages = ArrayList<AccessibilityNodeInfo>()
        var all = collect(root, nodes, pages)
        if (pages.isNotEmpty()) {
            pages.forEach { it.refresh() }
            if (pages.none { it.childCount > 0 }) forget()
            nodes.clear()
            pages.clear()
            all = collect(appWindow()?.second ?: root, nodes, pages)
            pagesUnread = pages.isNotEmpty()
        }
        val numbers = nodes.map { ids.id(it.info, it.node.looks(it.row)) }
        ids.trim()
        val keyboard = keyboard()
        val display = display()
        return ScreenView(app(root) ?: ScreenApp("", ""), display.x, display.y, keyboard, nodes.map { it.node }, cut = !all, ids = numbers, unread = pages.isNotEmpty())
    }

    @Volatile var pagesUnread = false
        private set

    private fun forget() {
        if (elsewhere != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCache()
    }

    private class Listed(
        val info: AccessibilityNodeInfo,
        val node: ScreenNode,
        val row: String,
    )

    private fun rowText(row: AccessibilityNodeInfo) = listOf(row.text ?: row.contentDescription ?: "", inner(row, fields = false)).joinToString(" ").trim()

    private fun rowAround(n: AccessibilityNodeInfo): String {
        var below = n
        var above = n.parent
        while (above != null) {
            if (above.collectionInfo != null) return if (below === n) "" else rowText(below)
            below = above
            above = above.parent
        }
        return ""
    }

    private fun collect(
        root: AccessibilityNodeInfo,
        out: MutableList<Listed>,
        unread: MutableList<AccessibilityNodeInfo>,
    ): Boolean {
        var seen = 0
        var all = true

        fun walk(
            n: AccessibilityNodeInfo,
            parent: Int?,
            row: String,
            isRow: Boolean,
        ) {
            if (out.size >= MAX_NODES || seen++ >= MAX_SEEN) {
                all = false
                return
            }
            if (n.childCount == 0 && n.isVisibleToUser && n.className?.toString() == WEB_VIEW) unread += n
            val node = if (n.isVisibleToUser) describe(n) else null
            if (node != null) out += Listed(n, node.copy(parent = parent), row)
            val above = if (node != null) out.lastIndex else parent
            val list = n.collectionInfo != null
            val around = if (isRow) rowText(n) else row
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, above, if (list) "" else around, isRow = list) }
        }
        walk(root, null, "", isRow = false)
        return all
    }

    private fun describe(n: AccessibilityNodeInfo): ScreenNode? {
        val text = if (n.isShowingHintText) "" else n.text?.toString().orEmpty().trim()
        val label = labels(n).ifEmpty { n.hintText?.toString().orEmpty().trim() }.ifEmpty { if (n.isEditable && text.isEmpty()) inner(n) else "" }
        val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) n.stateDescription?.toString().orEmpty().trim() else ""
        val desc = n.contentDescription?.toString().orEmpty().trim()
        val acts = n.isClickable || n.isLongClickable || n.isEditable || n.isScrollable || n.isCheckable
        if (text.isEmpty() && desc.isEmpty() && label.isEmpty() && !acts) return null
        val shown = text.ifEmpty { if (desc.isEmpty() && !n.isEditable && !n.isScrollable) inner(n).takeIf { it.length <= MAX_TEXT }.orEmpty() else "" }
        val r = n.bounds()
        return ScreenNode(
            role = n.className?.toString().orEmpty().substringAfterLast('.'),
            text = shown.take(if (n.isEditable) MAX_FIELD else MAX_TEXT),
            desc = desc.take(MAX_TEXT),
            res = n.viewIdResourceName.orEmpty().substringAfter(":id/"),
            bounds = listOf(r.left, r.top, r.right, r.bottom),
            click = n.isClickable || n.isLongClickable,
            edit = n.isEditable,
            scroll = n.isScrollable,
            checked = if (n.isCheckable) n.isChecked else null,
            selected = n.isSelected,
            focused = n.isFocused,
            label = label.take(MAX_TEXT),
            state = state.take(MAX_TEXT),
            disabled = !n.isEnabled,
            range = n.rangeInfo?.takeIf { it.max > it.min }?.let { ScreenRange(it.min, it.max, it.current) },
        )
    }

    private fun labels(n: AccessibilityNodeInfo): String {
        val newer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
        val own = if (newer) n.supplementalDescription?.toString().orEmpty().trim() else ""
        if (own.isNotEmpty()) return own
        val by: List<AccessibilityNodeInfo?> = if (newer) n.labeledByList else listOf(n.labeledBy)
        return by.filterNotNull().joinToString(" ") { (it.text ?: it.contentDescription)?.toString()?.trim().orEmpty().ifEmpty { inner(it, fields = false) } }.trim()
    }

    private fun inner(
        n: AccessibilityNodeInfo,
        fields: Boolean = true,
    ): String {
        val words = ArrayList<String>()

        fun walk(c: AccessibilityNodeInfo) {
            if (words.sumOf { it.length } > MAX_TEXT || !fields && c.isEditable) return
            (c.text ?: c.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(words::add)
            for (i in 0 until c.childCount) c.getChild(i)?.let(::walk)
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let(::walk)
        return words.joinToString(" ")
    }

    fun offScreen(text: String): AccessibilityNodeInfo? {
        val todo = ArrayDeque(listOfNotNull(appWindow()?.second))
        var best: Pair<AccessibilityNodeInfo, Int>? = null
        var seen = 0
        while (todo.isNotEmpty() && seen++ < MAX_SEARCHED) {
            val n = todo.removeLast()
            val named = if (n.isEditable || n.isCheckable || n.rangeInfo != null || n.isClickable) labels(n) else ""
            val said = listOfNotNull(n.text, n.contentDescription, n.hintText, named).map { it.toString().trim() }.filter { it.isNotEmpty() }
            if (said.any { it.equals(text, true) }) return n
            val length = said.filter { it.contains(text, true) }.minOfOrNull { it.length }
            if (length != null && length < (best?.second ?: Int.MAX_VALUE)) best = n to length
            for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let(todo::addLast)
        }
        return best?.first
    }

    fun written(
        view: ScreenView,
        found: List<ScreenNode>,
    ): ScreenView {
        val r = Rect()
        val screen = display().let { it.x.toLong() * it.y }
        val small = windows.filter { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }.map { w -> Rect().also(w::getBoundsInScreen) }.filter { it.width().toLong() * it.height() < screen / SMALL }
        val under = windows.filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }.sortedByDescending { it.layer }.map { it to it.root?.packageName?.toString() }
        val times = HashMap<String, Int>()
        val shown = LinkedHashMap<Int, Pair<ScreenNode, Written>>()
        for (n in found) {
            val at = Written((n.bounds[0] + n.bounds[2]) / 2, (n.bounds[1] + n.bounds[3]) / 2, view.app.pkg)
            if (small.any { it.contains(at.x, at.y) }) continue
            if (under.firstOrNull { (w, _) -> w.getBoundsInScreen(r); r.contains(at.x, at.y) }?.second != view.app.pkg) continue
            val nth = times.merge(n.text, 1, Int::plus)
            shown[ids.id(WORD, n.looks("$nth"))] = n to at
        }
        ids.trim()
        words = shown.mapValues { it.value.second }
        return if (shown.isEmpty()) view else view.with(shown.values.map { it.first }, shown.keys.toList())
    }

    fun word(id: Int): Pair<Int, Int>? = words[id]?.takeIf { appAt(it.x, it.y)?.pkg == it.pkg }?.let { it.x to it.y }

    fun node(id: Int): AccessibilityNodeInfo? {
        val (known, looks) = ids.node(id) ?: return null
        val node = known as? AccessibilityNodeInfo ?: return null
        return node.takeIf { it.refresh() && it.isVisibleToUser && describe(it)?.looks(rowAround(it)) == looks }
    }

    fun appAt(
        x: Int,
        y: Int,
    ): ScreenApp? {
        val r = Rect()
        val window =
            windows
                .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
                .sortedByDescending { it.layer }
                .firstOrNull { it.getBoundsInScreen(r); r.contains(x, y) }
        return app(window?.root)
    }

    fun input(): AccessibilityNodeInfo? =
        if (elsewhere != null) windows.firstNotNullOfOrNull { w -> w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } } else service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && it.window?.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }

    suspend fun inputApp(): ScreenApp? {
        var tries = 0
        while (input() == null && tries++ < TRIES) delay(FOCUS_AGAIN_MS)
        return app(input())
    }

    fun scrollable(id: Int?): AccessibilityNodeInfo? {
        if (id != null) return node(id)?.upTo { it.isScrollable }
        val root = appWindow()?.second ?: return null
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0L
        val todo = ArrayDeque(listOf(root))
        var seen = 0
        while (todo.isNotEmpty() && seen++ < MAX_SEEN) {
            val n = todo.removeFirst()
            if (n.isVisibleToUser && n.isScrollable) {
                val r = n.bounds()
                val area = r.width().toLong() * r.height()
                if (area > bestArea) {
                    best = n
                    bestArea = area
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let(todo::addLast)
        }
        return best
    }

    private companion object {
        const val MAX_NODES = 500
        const val MAX_KNOWN = 5_000
        const val MAX_SEEN = 2_000
        const val MAX_SEARCHED = 10_000
        const val MAX_TEXT = 200
        const val MAX_FIELD = 4_000
        const val TRIES = 10
        const val AGAIN_MS = 100L
        const val STILL_TRIES = 20
        const val STILL_MS = 50L
        const val FOCUS_AGAIN_MS = 150L
        const val SORT_MS = 100L
        const val MAX_OTHERS = 40
        const val WORD = "word"
        const val SMALL = 4
        const val BAR = 7
    }
}

internal const val WEB_VIEW = "android.webkit.WebView"

internal fun AccessibilityNodeInfo.bounds() = Rect().also(::getBoundsInScreen)

internal fun AccessibilityNodeInfo.upTo(what: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
    var n: AccessibilityNodeInfo? = this
    while (n != null && !what(n)) n = n.parent
    return n
}
