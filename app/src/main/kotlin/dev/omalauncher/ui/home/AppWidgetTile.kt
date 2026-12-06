package dev.omalauncher.ui.home

import android.appwidget.AppWidgetHostView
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.R
import dev.omalauncher.ui.LauncherStyle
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
    val view = remember(item.id, context) { appWidgets.createView(context, item) }
    val framed = if (focused) modifier.frame(LauncherStyle.focusWidth, LauncherStyle.focusBorder) else modifier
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
