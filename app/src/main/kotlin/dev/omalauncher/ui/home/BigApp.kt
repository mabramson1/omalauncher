package dev.omalauncher.ui.home

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import dev.omalauncher.Runtime
import dev.omalauncher.page.Trim
import dev.omalauncher.theme.Palette
import dev.omalauncher.widgets.render.TileApp
import kotlinx.coroutines.flow.first

internal class BigApp(
    val tile: TileApp,
    val from: Rect,
    val grows: (Boolean) -> Unit,
)

internal fun LauncherState.grow(tile: TileApp) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || tile !is EmbeddedApp) return
    grow(BigApp(tile, tile.bounds, tile::grows))
}

@Composable
internal fun BigAppPage(
    runtime: Runtime,
    state: LauncherState,
) {
    val app = state.big ?: return
    val tile = app.tile
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || tile !is EmbeddedApp) return
    LaunchedEffect(app) {
        snapshotFlow { tile.big }.first { !it }
        if (state.big === app) state.shrunk()
    }
    BackHandler(onBack = state::shrink)
    val leaves = Leaves(Modifier.sidewaysLeaves(state::shrink), adjusts = {}, grows = {}, now = state::shrink)
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val whole = Rect(0f, 0f, size.width, size.height)
                val now = grown(app.from, whole, state.growth.value)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = now.width / whole.width
                scaleY = now.height / whole.height
                translationX = now.left
                translationY = now.top
            }
            .background(Palette.background)
            .clickable(interactionSource = null, indication = null) {}
            .safePadding(),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) { LiveBox(tile, tile.dress.copy(zoom = 1.0, trim = Trim()), hidden = { false }, leaves) }
        LeaveStrip(leaves.strip.held(twice = state::shrink) {})
    }
}
