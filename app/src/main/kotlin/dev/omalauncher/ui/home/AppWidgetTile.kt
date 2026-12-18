package dev.omalauncher.ui.home

import android.appwidget.AppWidgetHostView
import android.content.res.Configuration
import android.util.SparseIntArray
import android.view.ContextThemeWrapper
import androidx.annotation.RequiresApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import dev.omalauncher.theme.Palette
import dev.omalauncher.widgets.WidgetColors
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.R
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.frame
import dev.omalauncher.widgets.AppWidgetItem
import dev.omalauncher.widgets.AppWidgets

@Composable
internal fun AppWidgetTile(
    item: AppWidgetItem,
    appWidgets: AppWidgets,
    focused: Boolean,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dark = !Palette.isLight
    val systemUiMode = LocalConfiguration.current.uiMode
    val accent = Palette.accent.toArgb()
    val background = Palette.background.toArgb()
    val view =
        remember(item.id, context, dark, systemUiMode) {
            val themed =
                ContextThemeWrapper(context, 0).apply {
                    applyOverrideConfiguration(
                        Configuration().apply { uiMode = (systemUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO },
                    )
                }
            appWidgets.createView(themed, item)
        }
    if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        LaunchedEffect(view, accent, background) { view.setColorResources(systemColors(context, accent, background)) }
    }
    val shape = LauncherStyle.shape()
    val framed = (if (focused) modifier.frame(LauncherStyle.focusWidth, LauncherStyle.focusBorder) else modifier).clip(shape)
    if (view == null) {
        Box(framed.padding(4.dp), contentAlignment = Alignment.Center) { TileLabel(stringResource(R.string.home_android_widget_gone)) }
        return
    }
    Box(framed) {
        AndroidView(
            factory = { view },
            modifier =
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { size -> view.reportSize(size, density.density) },
        )
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun systemColors(
    context: android.content.Context,
    accent: Int,
    background: Int,
): SparseIntArray {
    val out = SparseIntArray()
    for ((name, color) in WidgetColors.system(accent, background)) {
        val id = context.resources.getIdentifier(name, "color", "android")
        if (id != 0) out.put(id, color)
    }
    return out
}

private fun AppWidgetHostView.reportSize(
    size: IntSize,
    density: Float,
) {
    if (size.width <= 0 || size.height <= 0) return
    val w = size.width / density
    val h = size.height / density
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        updateAppWidgetSize(Bundle(), listOf(SizeF(w, h)))
    } else {
        @Suppress("DEPRECATION")
        updateAppWidgetSize(null, w.toInt(), h.toInt(), w.toInt(), h.toInt())
    }
}
