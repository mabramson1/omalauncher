package dev.omalauncher.ui.home

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.omalauncher.R
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.PanelSearchField
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.widgets.AppWidgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class OfferedWidget(
    val info: AppWidgetProviderInfo,
    val app: String,
    val label: String,
    val cells: Pair<Int, Int>,
    val work: Boolean,
)

private sealed interface PickerRow {
    data class App(val name: String, val work: Boolean) : PickerRow

    class Widget(val offered: OfferedWidget) : PickerRow
}

@Composable
internal fun AppWidgetPicker(
    appWidgets: AppWidgets,
    onPick: (AppWidgetProviderInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val offered by produceState<List<OfferedWidget>?>(null) { value = withContext(Dispatchers.IO) { offered(context, appWidgets) } }
    var query by remember { mutableStateOf("") }
    OverlayPanel(stringResource(R.string.home_android_widgets_title), onDismiss, contentWidth = ReadingWidth) {
        PanelSearchField(query, { query = it }, stringResource(R.string.home_android_widgets_search), autoFocus = false)
        Spacer(Modifier.height(8.dp))
        val all = offered ?: return@OverlayPanel
        val q = query.trim()
        val shown = if (q.isEmpty()) all else all.filter { it.app.contains(q, ignoreCase = true) || it.label.contains(q, ignoreCase = true) }
        if (shown.isEmpty()) {
            BasicText(stringResource(R.string.home_android_widgets_none), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Body))
            return@OverlayPanel
        }
        val rows =
            shown.groupBy { it.app to it.work }.flatMap { (app, widgets) ->
                listOf<PickerRow>(PickerRow.App(app.first, app.second)) + widgets.map { PickerRow.Widget(it) }
            }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(rows) { row ->
                when (row) {
                    is PickerRow.App ->
                        BasicText(
                            if (row.work) stringResource(R.string.home_android_widgets_work, row.name) else row.name,
                            style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item),
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    is PickerRow.Widget -> WidgetRow(row.offered) { onPick(row.offered.info) }
                }
            }
        }
    }
}

@Composable
private fun WidgetRow(
    widget: OfferedWidget,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val preview by produceState<ImageBitmap?>(null, widget.info) { value = withContext(Dispatchers.IO) { appWidgetPreview(context, widget.info) } }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
            preview?.let { Image(it, widget.label, Modifier.widthIn(max = 96.dp).heightIn(max = 96.dp), contentScale = ContentScale.Fit) }
        }
        Column(Modifier.weight(1f)) {
            BasicText(widget.label, style = Mono.copy(fontSize = TextSize.Body), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(
                stringResource(R.string.home_android_widget_cells, widget.cells.first, widget.cells.second),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
        }
    }
}

private fun offered(
    context: Context,
    appWidgets: AppWidgets,
): List<OfferedWidget> {
    val pm = context.packageManager
    val apps = context.getSystemService(LauncherApps::class.java)
    val me = Process.myUserHandle()
    return appWidgets.providers().mapNotNull { info ->
        runCatching {
            OfferedWidget(
                info = info,
                app = pm.getApplicationLabel(apps.getApplicationInfo(info.provider.packageName, 0, info.profile)).toString(),
                label = info.loadLabel(pm),
                cells = appWidgets.cellsOf(info),
                work = info.profile != me,
            )
        }.getOrNull()
    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, OfferedWidget::app).thenBy(OfferedWidget::work).thenBy(String.CASE_INSENSITIVE_ORDER, OfferedWidget::label))
}

internal fun appWidgetPreview(
    context: Context,
    info: AppWidgetProviderInfo,
): ImageBitmap? =
    runCatching {
        val dpi = context.resources.displayMetrics.densityDpi
        val drawable = info.loadPreviewImage(context, dpi) ?: info.loadIcon(context, dpi) ?: return null
        val max = (96 * context.resources.displayMetrics.density).toInt()
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: max
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: max
        val scale = minOf(1f, max.toFloat() / maxOf(w, h))
        drawable.toBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1)).asImageBitmap()
    }.getOrNull()
