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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize

@Composable
internal fun OrbCaption(text: String) {
    val shape = LauncherStyle.shape(12.dp)
    BasicText(
        text,
        style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Small),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .padding(top = 8.dp, start = 24.dp, end = 24.dp)
                .widthIn(max = 360.dp)
                .clip(shape)
                .background(Palette.background)
                .border(1.dp, Palette.accent, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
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
