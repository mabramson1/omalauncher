package dev.omalauncher.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize

@Composable
internal fun OrbCaption(
    text: String,
    sized: (Pair<Int, Int>) -> Unit,
) {
    val shape = LauncherStyle.shape(10.dp)
    BasicText(
        text,
        style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Small),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .widthIn(max = 220.dp)
                .onSizeChanged { sized(it.width to it.height) }
                .clip(shape)
                .background(Palette.background.copy(alpha = 0.8f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
fun TapOutline(
    width: Dp,
    height: Dp,
) {
    val shape = LauncherStyle.shape(8.dp)
    Box(Modifier.size(width, height).border(3.dp, Palette.accent, shape).background(Palette.accent.copy(alpha = 0.15f), shape))
}
