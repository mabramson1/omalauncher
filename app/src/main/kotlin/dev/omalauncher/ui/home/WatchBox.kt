package dev.omalauncher.ui.home

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.hidden.Background
import dev.omalauncher.hidden.Background.Phase
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.voice.glimpses
import dev.omalauncher.widgets.render.TileApp

internal class WatchTile(
    val runtime: Runtime,
) : TileApp {
    override val bounds = Rect.Zero
    override val canGoBack get() = false

    override fun back() {}

    override fun clearFocus() {}

    override fun close() {}
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun WatchBox(
    tile: WatchTile,
    hidden: () -> Boolean,
    modifier: Modifier,
) {
    val background = tile.runtime.background
    Box(modifier.fillMaxSize().background(Palette.background).clickable(enabled = background != null) { background?.show() }) {
        if (background == null) return@Box Resting(stringResource(R.string.watch_not_here), null)
        val picture = if (background.hasScreen) glimpses(background, shows = { !hidden() }) else null
        if (picture == null) {
            Resting(
                if (background.working) stringResource(R.string.background_state_starting) else stringResource(if (background.door.paired) R.string.background_about else R.string.background_not_paired),
                background.said.takeIf { background.phase == Phase.Done || background.phase == Phase.Stuck },
            )
        } else {
            Image(picture.asImageBitmap(), stringResource(R.string.background_live), Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Fit)
        }
        if (background.phase != Phase.Off && picture != null) Doing(background, Modifier.align(Alignment.BottomCenter))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Doing(
    background: Background,
    modifier: Modifier,
) = Row(modifier.fillMaxWidth().background(Palette.background.copy(alpha = 0.85f)).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val asks = background.question
    val line = asks?.text ?: if (background.working) background.steps.lastOrNull() ?: background.goal else background.said
    BasicText(
        line,
        Modifier.weight(1f).padding(vertical = 4.dp),
        style = Mono.copy(color = if (asks != null) Palette.accent else Palette.foreground, fontSize = TextSize.Small),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (background.working) BracketAction(stringResource(R.string.skydive_stop), Palette.red) { background.stop() }
}

@Composable
private fun Resting(
    about: String,
    last: String?,
) = Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
    BasicText(stringResource(R.string.background_title), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))
    BasicText(about, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
    last?.let { BasicText(it, style = Mono.copy(fontSize = TextSize.Small), maxLines = 4, overflow = TextOverflow.Ellipsis) }
}
