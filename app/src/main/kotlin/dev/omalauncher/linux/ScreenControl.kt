package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool

data class ScreenApp(
    val pkg: String,
    val label: String,
)

data class ScreenNode(
    val role: String,
    val text: String,
    val desc: String,
    val res: String,
    val bounds: List<Int>,
    val click: Boolean = false,
    val edit: Boolean = false,
    val scroll: Boolean = false,
    val checked: Boolean? = null,
    val selected: Boolean = false,
    val focused: Boolean = false,
    val label: String = "",
    val state: String = "",
    val disabled: Boolean = false,
    val range: ScreenRange? = null,
    val parent: Int? = null,
    val pictured: Boolean = false,
) {
    val said: List<String> get() = listOf(text, desc, label).filter { it.isNotEmpty() }

    val plain: Boolean get() = !click && !edit && !scroll && checked == null && !selected && !focused && !disabled && state.isEmpty() && range == null
}

data class ScreenRange(
    val min: Float,
    val max: Float,
    val now: Float,
)

data class ScreenView(
    val app: ScreenApp,
    val width: Int,
    val height: Int,
    val keyboard: Boolean,
    val nodes: List<ScreenNode>,
    val cut: Boolean = false,
    val ids: List<Int> = nodes.indices.toList(),
    val unread: Boolean = false,
) {
    val pictureOnly: Boolean
        get() {
            val listed = nodes.filterNot { it.pictured }
            return listed.none { it.acts && it.named } && listed.count { it.named } <= FEW_WORDS
        }

    fun with(
        words: List<ScreenNode>,
        numbers: List<Int>,
    ): ScreenView = copy(nodes = nodes + words, ids = ids + numbers)

    fun switchAt(at: Int): Boolean? =
        nodes[at].checked ?: nodes.withIndex().firstOrNull { (_, n) -> n.checked != null && generateSequence(n.parent) { nodes[it].parent }.any { it == at } }?.value?.checked

    fun listed(): ScreenView {
        val kept = nodes.indices.filterNot { nodes[it].pictured }
        return if (kept.size == nodes.size) this else copy(nodes = kept.map(nodes::get), ids = kept.map(ids::get))
    }

    private fun repeatsItsRow(node: ScreenNode): Boolean {
        if (!node.plain) return false
        val rows = generateSequence(node.parent) { nodes[it].parent }.map { nodes[it] }
        return rows.any { row -> row.click && node.said.all { it in row.text || it in row.desc } }
    }

    fun json(notes: List<String> = emptyList()): String {
        val lines = nodes.withIndex().filterNot { repeatsItsRow(it.value) }.mapNotNull { (at, _) -> Json.write(line(at)) }
        return Json.write(head(notes)).orEmpty().removeSuffix("}") + ",\"nodes\":[\n" + lines.joinToString(",\n") + "\n]}"
    }

    internal fun line(at: Int): Value = nodes[at].json(ids[at])

    fun brief(max: Int): String {
        val told = nodes.withIndex().filterNot { repeatsItsRow(it.value) }.mapNotNull { (at, n) -> n.brief(ids[at], width, height)?.let { !n.plain to it } }.toMutableList()
        var length = told.sumOf { it.second.length + 1 }
        var cut = cut
        for (at in told.indices.reversed()) {
            if (length <= max) break
            if (told[at].first) continue
            length -= told.removeAt(at).second.length + 1
            cut = true
        }
        while (length > max && told.isNotEmpty()) {
            length -= told.removeAt(told.lastIndex).second.length + 1
            cut = true
        }
        return buildString {
            append(app.label)
            if (keyboard) append(", keyboard open")
            for ((_, line) in told) append('\n').append(line)
            if (cut) append("\n(there's more than fits here)")
            if (unread) append("\n(the web page on it isn't listed)")
        }
    }

    private fun head(notes: List<String>): Value =
        Obj(
            mapOf(
                "app" to Str(app.pkg),
                "label" to Str(app.label),
                "width" to Num(width.toDouble()),
                "height" to Num(height.toDouble()),
                "keyboard" to bool(keyboard),
            ) + (if (cut) mapOf("cut" to bool(true)) else emptyMap()) + (if (notes.isNotEmpty()) mapOf("notes" to Lst(notes.map(::Str))) else emptyMap()),
        )
}

private const val FEW_WORDS = 2

internal val ScreenNode.acts get() = click || edit || checked != null

internal val ScreenNode.named get() = edit || said.isNotEmpty()

internal fun ScreenNode.brief(
    id: Int,
    width: Int,
    height: Int,
): String? {
    val name = said.distinct().joinToString(" · ").replace('\n', ' ').take(BRIEF_NAME)
    if (plain) return name.ifEmpty { null }?.let { "\"$it\"" }
    val on = checked
    val what =
        when {
            pictured -> ""
            edit -> "field"
            range != null -> "slider ${range.now} of ${range.min}–${range.max}"
            on != null -> if (on) "switch, on" else "switch, off"
            click -> "button"
            scroll -> "list"
            else -> "text"
        }
    val place = if (width > 0 && height > 0) " at ${(bounds[0] + bounds[2]) * 50 / width}% ${(bounds[1] + bounds[3]) * 50 / height}%" else ""
    val more = listOfNotNull(state.ifEmpty { null }, "selected".takeIf { selected }, "focused".takeIf { focused }, "disabled".takeIf { disabled })
    return "[$id] ${if (what.isEmpty()) "" else "$what "}\"${name.ifEmpty { res.replace('_', ' ') }}\"" + place + if (more.isEmpty()) "" else more.joinToString(", ", " (", ")")
}

private const val BRIEF_NAME = 120

internal fun ScreenNode.json(id: Int): Value =
    Obj(
        buildMap {
            put("id", Num(id.toDouble()))
            put("role", Str(role))
            if (text.isNotEmpty()) put("text", Str(text))
            if (desc.isNotEmpty() && desc != text) put("desc", Str(desc))
            if (label.isNotEmpty() && label != text && label != desc) put("label", Str(label))
            if (state.isNotEmpty()) put("state", Str(state))
            if (res.isNotEmpty()) put("res", Str(res))
            put("bounds", Lst(bounds.map { Num(it.toDouble()) }))
            if (click) put("click", bool(true))
            if (edit) put("edit", bool(true))
            if (scroll) put("scroll", bool(true))
            checked?.let { put("checked", bool(it)) }
            if (selected) put("selected", bool(true))
            if (focused) put("focused", bool(true))
            if (disabled) put("disabled", bool(true))
            range?.let { r -> put("range", Lst(listOf(r.min, r.max, r.now).map { Num(it.toDouble()) })) }
        },
    )

enum class ScrollWay { Up, Down, Left, Right }

enum class ScreenKey { Enter, Tab, Backspace, Delete, Escape, Space, Up, Down, Left, Right, Home, End, PageUp, PageDown, SelectAll, Copy, Cut, Paste }

enum class ScreenReveal { Shown, NotListed, NotOnThePage }

enum class ScreenPlace { Back, Home, Recents, Notifications, Quick }

class ScreenShot(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val mime: String = "image/png",
)

interface ScreenControl {
    fun locked(): Boolean

    suspend fun aside()

    suspend fun read(): ScreenView?

    fun hidden(): String?

    fun size(): Pair<Int, Int>? = null

    fun front(): ScreenApp? = null

    fun frontChangedAgo(): Long = Long.MAX_VALUE

    suspend fun shot(): ScreenShot?

    suspend fun glance(): ByteArray? = shot()?.bytes

    suspend fun glance(
        edge: Int,
        quality: Int,
    ): ByteArray? = glance()

    suspend fun look(
        edge: Int,
        again: Boolean = true,
    ): Pixels? = null

    suspend fun written(
        view: ScreenView,
        on: Pixels? = null,
    ): ScreenView = view

    fun quietFor(): Long = 0

    suspend fun quickShot(): ScreenShot? = shot()

    fun nodeApp(id: Int): ScreenApp?

    fun appAt(
        x: Int,
        y: Int,
    ): ScreenApp?

    suspend fun inputApp(): ScreenApp?

    suspend fun tap(id: Int): Boolean

    suspend fun tap(
        x: Int,
        y: Int,
    ): Boolean

    suspend fun hold(id: Int): Boolean

    suspend fun hold(
        x: Int,
        y: Int,
    ): Boolean

    suspend fun open(target: String): String?

    fun scrollApp(id: Int?): ScreenApp?

    suspend fun scroll(
        id: Int?,
        way: ScrollWay,
    ): Boolean

    fun reveal(text: String): ScreenReveal

    fun field(id: Int): Boolean

    fun focused(id: Int): Boolean

    suspend fun swipe(
        from: Pair<Int, Int>,
        to: Pair<Int, Int>,
        ms: Long,
    ): Boolean

    suspend fun drag(
        from: Pair<Int, Int>,
        to: Pair<Int, Int>,
        pressMs: Long,
        ms: Long,
    ): Boolean = swipe(from, to, ms)

    fun type(text: String): Boolean

    fun fill(text: String): Boolean

    fun key(key: ScreenKey): Boolean?

    suspend fun zoom(
        into: Boolean,
        x: Int,
        y: Int,
    ): Boolean

    fun set(
        id: Int,
        value: Float,
    ): Boolean

    fun go(place: ScreenPlace): Boolean

    suspend fun settle()

    suspend fun settleSoon() = settle()
}

enum class ScreenAnswer { Yes, No, Unanswered, NotAsked }

fun interface ScreenConsent {
    suspend fun ask(app: ScreenApp): ScreenAnswer

    fun granted(app: ScreenApp): Boolean = false
}
