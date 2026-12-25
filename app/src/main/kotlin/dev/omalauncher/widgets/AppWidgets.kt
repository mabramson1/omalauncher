package dev.omalauncher.widgets

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.edit
import dev.omalauncher.upgrade.Versioned
import dev.omalauncher.upgrade.mapObjects
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

data class AppWidgetItem(
    override val key: String,
    override val page: Int,
    val id: Int,
    val provider: ComponentName,
    val profile: Long?,
    val cells: Pair<Int, Int>,
    val minCells: Pair<Int, Int>,
) : HomeItem {
    override val size get() = cells
    override val minSize get() = minCells
}

fun cellsFor(
    px: Int,
    cellPx: Float,
    gapPx: Int,
): Int = if (px <= 0 || cellPx <= 0f) 1 else ceil((px + gapPx) / cellPx).toInt().coerceAtLeast(1)

fun needsConfiguring(info: AppWidgetProviderInfo): Boolean {
    if (info.configure == null) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val optional = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        val reconfigurable = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
        if (optional && reconfigurable) return false
    }
    return true
}

private class HomeAppWidgetHost(
    context: Context,
    id: Int,
) : AppWidgetHost(context, id) {
    override fun onCreateView(
        context: Context,
        appWidgetId: Int,
        appWidget: AppWidgetProviderInfo?,
    ): AppWidgetHostView = ScrollingAppWidgetHostView(context)
}

private class ScrollingAppWidgetHostView(
    context: Context,
) : AppWidgetHostView(context) {
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && scrollsAt(this, ev.x, ev.y)) parent?.requestDisallowInterceptTouchEvent(true)
        return super.onInterceptTouchEvent(ev)
    }
}

private fun scrollsAt(
    view: View,
    x: Float,
    y: Float,
): Boolean {
    if (view.canScrollVertically(1) || view.canScrollVertically(-1)) return true
    if (view !is ViewGroup) return false
    for (i in view.childCount - 1 downTo 0) {
        val child = view.getChildAt(i)
        if (child.visibility != View.VISIBLE) continue
        val cx = x + view.scrollX - child.left
        val cy = y + view.scrollY - child.top
        if (cx >= 0 && cy >= 0 && cx < child.width && cy < child.height && scrollsAt(child, cx, cy)) return true
    }
    return false
}

class AppWidgets(
    context: Context,
    private val layout: WidgetLayout,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("appwidgets", Context.MODE_PRIVATE)
    private val manager = AppWidgetManager.getInstance(app)
    private val users = app.getSystemService(UserManager::class.java)
    private val host = HomeAppWidgetHost(app, HOST_ID)
    val items = mutableStateListOf<AppWidgetItem>()

    init {
        (Versioned.read(prefs.getString(ITEMS, null), VERSION) as? JSONArray)?.let { array ->
            items += array.mapObjects(::parse)
        }
        val kept = items.mapTo(HashSet()) { it.id }
        runCatching { host.appWidgetIds.filter { it !in kept }.forEach(host::deleteAppWidgetId) }
            .onFailure { Log.w("appwidgets", "couldn't drop unused widget ids", it) }
    }

    var onSave: () -> Unit = {}

    fun onGrid(screen: Screen = layout.screen): List<HomeItem> {
        if (screen == Screen.MAIN) return items.toList()
        layout.pageStamp
        return items.map { it.copy(page = layout.page(it.key, screen) ?: screen.fromMain(it.page)) }
    }

    fun providers(): List<AppWidgetProviderInfo> =
        users.userProfiles.flatMap { user -> runCatching { manager.getInstalledProvidersForProfile(user) }.getOrDefault(emptyList()) }

    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun allocate(): Int = host.allocateAppWidgetId()

    fun bind(
        id: Int,
        info: AppWidgetProviderInfo,
    ): Boolean = runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)

    fun discard(id: Int) {
        if (items.none { it.id == id }) runCatching { host.deleteAppWidgetId(id) }
    }

    fun reconfigurable(item: AppWidgetItem): Boolean {
        val info = info(item.id) ?: return false
        return info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    }

    fun configure(
        activity: Activity,
        id: Int,
        requestCode: Int,
    ) = host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null)

    fun createView(
        context: Context,
        item: AppWidgetItem,
    ): AppWidgetHostView? {
        val info = info(item.id) ?: return null
        return runCatching { host.createView(context, item.id, info) }.getOrNull()
    }

    fun startListening() {
        runCatching { host.startListening() }.onFailure { Log.w("appwidgets", "couldn't listen for widget updates", it) }
    }

    fun stopListening() {
        runCatching { host.stopListening() }
    }

    fun add(
        id: Int,
        page: Int,
    ) {
        val info = info(id) ?: return discard(id)
        val cells = cellsOf(info)
        val resizes = info.resizeMode != AppWidgetProviderInfo.RESIZE_NONE
        val minCells =
            if (resizes) {
                cellsOf(info.minResizeWidth.takeIf { it > 0 } ?: info.minWidth, info.minResizeHeight.takeIf { it > 0 } ?: info.minHeight, null)
                    .let { (w, h) -> minOf(w, cells.first) to minOf(h, cells.second) }
            } else {
                cells
            }
        val item = AppWidgetItem(keyOf(id), page, id, info.provider, serialOf(info.profile), cells, minCells)
        items.removeAll { it.id == id }
        if (layout.screen == Screen.MAIN) {
            items += item
        } else {
            items += item.copy(page = 1)
            layout.setPage(item.key, page)
        }
        save()
    }

    fun setAside(key: String): AppWidgetItem? {
        val item = items.firstOrNull { it.key == key } ?: return null
        items.remove(item)
        save()
        return item
    }

    fun putBack(item: AppWidgetItem) {
        if (items.any { it.id == item.id }) return
        items += item
        save()
    }

    fun remove(key: String) {
        val gone = items.filter { it.key == key }
        if (gone.isEmpty()) return
        items.removeAll { it.key == key }
        gone.forEach { discard(it.id) }
        save()
    }

    fun move(
        key: String,
        page: Int,
        screen: Screen = layout.screen,
    ) {
        if (screen != Screen.MAIN) return layout.setPage(key, page, screen)
        val i = items.indexOfFirst { it.key == key }
        if (i < 0) return
        items[i] = items[i].copy(page = page)
        save()
    }

    fun cellsOf(info: AppWidgetProviderInfo): Pair<Int, Int> = cellsOf(info.minWidth, info.minHeight, info)

    private fun cellsOf(
        widthPx: Int,
        heightPx: Int,
        info: AppWidgetProviderInfo?,
    ): Pair<Int, Int> {
        if (info != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
            return info.targetCellWidth to info.targetCellHeight
        }
        val density = app.resources.displayMetrics.density
        val (cellW, cellH, gap) = layout.geometry ?: Triple(DEFAULT_CELL_DP * density, DEFAULT_CELL_DP * density, Math.round(6 * density))
        return cellsFor(widthPx, cellW, gap).coerceAtMost(layout.columns) to cellsFor(heightPx, cellH, gap)
    }

    private fun serialOf(user: UserHandle): Long? = if (user == Process.myUserHandle()) null else users.getSerialNumberForUser(user)

    private fun keyOf(id: Int) = "$PREFIX$id"

    private fun parse(o: JSONObject): AppWidgetItem? {
        val provider = ComponentName.unflattenFromString(o.getString("provider")) ?: return null
        val id = o.getInt("id")
        return AppWidgetItem(
            key = keyOf(id),
            page = o.optInt("page", 1),
            id = id,
            provider = provider,
            profile = if (o.has("profile")) o.getLong("profile") else null,
            cells = o.optInt("w", 2) to o.optInt("h", 2),
            minCells = o.optInt("minW", 1) to o.optInt("minH", 1),
        )
    }

    private fun save() {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("page", item.page)
                    .put("provider", item.provider.flattenToString())
                    .putOpt("profile", item.profile)
                    .put("w", item.cells.first)
                    .put("h", item.cells.second)
                    .put("minW", item.minCells.first)
                    .put("minH", item.minCells.second),
            )
        }
        prefs.edit { putString(ITEMS, Versioned.write(VERSION, array)) }
        onSave()
    }

    companion object {
        const val PREFIX = "appwidget:"
        private const val HOST_ID = 0x6f6d61
        private const val ITEMS = "items"
        private const val VERSION = 1
        private const val DEFAULT_CELL_DP = 74
    }
}
