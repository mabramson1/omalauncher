package dev.omalauncher.widgets

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.upgrade.Versioned
import dev.omalauncher.upgrade.mapObjects
import org.json.JSONArray
import org.json.JSONObject

data class StackItem(
    override val key: String,
    override val page: Int,
    val members: List<HomeItem>,
    val shown: Int,
    val smart: Boolean = false,
    val led: Boolean = false,
) : HomeItem {
    val top: HomeItem get() = members[shown.mod(members.size)]
    override val size get() = top.size
    override val minSize get() = members.fold(1 to 1) { (w, h), m -> maxOf(w, m.minSize.first) to maxOf(h, m.minSize.second) }
}

data class StackEntry(
    val key: String,
    val page: Int,
    val members: List<String>,
    val shown: Int = 0,
    val smart: Boolean = false,
)

class Stacks(
    context: Context,
    private val layout: WidgetLayout,
) {
    private val prefs = context.getSharedPreferences("stacks", Context.MODE_PRIVATE)
    val entries = mutableStateListOf<StackEntry>()

    var onSave: () -> Unit = {}

    init {
        (Versioned.read(prefs.getString(ITEMS, null), VERSION) as? JSONArray)?.let { array ->
            entries +=
                array.mapObjects { o ->
                    val members = o.optJSONArray("members")?.let { m -> (0 until m.length()).map(m::getString) }.orEmpty()
                    StackEntry(o.getString("key"), o.optInt("page", 1), members, o.optInt("shown", 0), o.optBoolean("smart"))
                }
        }
    }

    private var moments by mutableStateOf(emptyList<Moment>())
    private var playing by mutableStateOf<String?>(null)
    private val passed = mutableStateMapOf<String, Set<Moment>>()

    fun happens(
        now: List<Moment>,
        plays: String?,
    ) {
        for ((key, over) in passed.toMap()) passed[key] = over.intersect(now.toSet())
        moments = now
        playing = plays
    }

    private fun leads(
        e: StackEntry,
        members: List<HomeItem>,
    ): Int? = lead(e, members, moments - passed[e.key].orEmpty(), playing)

    fun beSmart(
        key: String,
        on: Boolean,
    ) {
        val i = entries.indexOfFirst { it.key == key }
        if (i < 0) return
        passed.remove(key)
        entries[i] = entries[i].copy(smart = on)
        save()
    }

    fun of(member: String): StackEntry? = entries.firstOrNull { member in it.members }

    fun onGrid(
        items: List<HomeItem>,
        screen: Screen = layout.screen,
    ): List<HomeItem> {
        if (screen != Screen.MAIN) layout.pageStamp
        return group(entries, items, ::leads) { e -> if (screen == Screen.MAIN) e.page else layout.page(e.key, screen) ?: screen.fromMain(e.page) }
    }

    fun stack(
        target: HomeItem,
        item: HomeItem,
    ): String? {
        if (!stackable(item) || item is StackItem || item.key == target.key) return null
        val key =
            when (target) {
                is StackItem -> target.key
                else -> {
                    if (!stackable(target)) return null
                    val key = "stack:" + System.currentTimeMillis().toString(36)
                    for (screen in Screen.entries) {
                        layout.cell(target.key, screen)?.let { layout.set(key, it, screen) }
                        if (screen != Screen.MAIN) layout.page(target.key, screen)?.let { layout.setPage(key, it, screen) }
                    }
                    entries += StackEntry(key, target.page, listOf(target.key))
                    key
                }
            }
        val i = entries.indexOfFirst { it.key == key }
        if (i < 0) return null
        val e = entries[i]
        val members = e.members.filter { it != item.key } + item.key
        entries[i] = e.copy(members = members, shown = members.size - 1)
        for (member in members) for (screen in Screen.entries) layout.clearCell(member, screen)
        layout.save()
        save()
        return key
    }

    fun show(
        key: String,
        index: Int,
    ) {
        val i = entries.indexOfFirst { it.key == key }
        if (i < 0) return
        if (entries[i].smart) passed[key] = moments.toSet()
        if (entries[i].shown == index) return
        entries[i] = entries[i].copy(shown = index)
        save()
    }

    fun move(
        key: String,
        page: Int,
        screen: Screen = layout.screen,
    ) {
        if (screen != Screen.MAIN) return layout.setPage(key, page, screen)
        val i = entries.indexOfFirst { it.key == key }
        if (i < 0) return
        entries[i] = entries[i].copy(page = page)
        save()
    }

    fun unstack(key: String) {
        val e = entries.firstOrNull { it.key == key } ?: return
        val keep = e.members.getOrNull(e.shown.mod(e.members.size.coerceAtLeast(1)))
        handOver(e, keep)
    }

    fun leave(member: String) {
        val e = of(member) ?: return
        val rest = e.members - member
        val i = entries.indexOf(e)
        if (rest.size >= 2) {
            entries[i] = e.copy(members = rest, shown = e.shown.coerceAtMost(rest.size - 1))
            save()
        } else {
            handOver(e, rest.firstOrNull())
        }
    }

    fun putBack(
        before: List<StackEntry>,
        key: String,
    ) {
        val merged = putBack(before, entries.toList(), setOf(key)) { it.key }
        entries.clear()
        entries += merged
        save()
    }

    private fun handOver(
        e: StackEntry,
        heir: String?,
    ) {
        if (heir != null) {
            for (screen in Screen.entries) {
                layout.cell(e.key, screen)?.let { layout.set(heir, it, screen) }
                if (screen != Screen.MAIN) layout.page(e.key, screen)?.let { layout.setPage(heir, it, screen) }
            }
        }
        entries.remove(e)
        layout.remove(e.key)
        save()
    }

    private fun save() {
        val array = JSONArray()
        for (e in entries) array.put(JSONObject().put("key", e.key).put("page", e.page).put("members", JSONArray(e.members)).put("shown", e.shown).also { if (e.smart) it.put("smart", true) })
        prefs.edit { putString(ITEMS, Versioned.write(VERSION, array)) }
        onSave()
    }

    companion object {
        private const val ITEMS = "items"
        private const val VERSION = 1

        fun lead(
            e: StackEntry,
            members: List<HomeItem>,
            moments: List<Moment>,
            playing: String?,
        ): Int? {
            if (!e.smart) return null
            for (moment in moments) {
                val (at, fits) = members.map { moment.fits(it, playing) }.withIndex().maxByOrNull { it.value } ?: return null
                if (fits > 0) return at
            }
            return null
        }

        fun stackable(item: HomeItem) = (item is WidgetItem && !item.isFace) || item is AppWidgetItem || item is StackItem

        fun group(
            entries: List<StackEntry>,
            items: List<HomeItem>,
            leads: (StackEntry, List<HomeItem>) -> Int? = { _, _ -> null },
            pageOf: (StackEntry) -> Int,
        ): List<HomeItem> {
            if (entries.isEmpty()) return items
            val byKey = items.associateBy { it.key }
            val stacked = HashSet<String>()
            val stacks =
                entries.mapNotNull { e ->
                    val members = e.members.mapNotNull(byKey::get).filter { it !is StackItem && stackable(it) }
                    if (members.size < 2) return@mapNotNull null
                    members.mapTo(stacked) { it.key }
                    val lead = leads(e, members)
                    StackItem(e.key, pageOf(e), members, lead ?: e.shown.coerceIn(members.indices), e.smart, led = lead != null)
                }
            return items.filter { it.key !in stacked } + stacks
        }
    }
}
