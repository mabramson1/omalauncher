package dev.omalauncher.ui.voice

import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Skydive
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import kotlinx.coroutines.delay

@Composable
fun SkydivePill(skydive: Skydive) {
    var open by remember { mutableStateOf(false) }
    val shape = LauncherStyle.shape(16.dp)
    val state =
        when (skydive.state) {
            Skydive.State.Off -> ""
            Skydive.State.Connecting -> stringResource(R.string.skydive_connecting)
            Skydive.State.Listening -> stringResource(R.string.skydive_listening)
            Skydive.State.Speaking -> stringResource(R.string.skydive_speaking)
            Skydive.State.Acting -> stringResource(R.string.skydive_acting)
        }
    val dot = if (skydive.state == Skydive.State.Acting) Palette.accent else if (skydive.state == Skydive.State.Speaking) Palette.green else Palette.red
    Column(
        Modifier
            .widthIn(max = PILL_WIDTH)
            .background(Palette.background.copy(alpha = 0.92f), shape)
            .border(1.dp, Palette.muted.copy(alpha = 0.4f), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(dot, LauncherStyle.shape(4.dp)))
            BasicText(state, Modifier.clickable { open = !open }, style = Mono.copy(fontSize = TextSize.Small))
            if (skydive.startedAt > 0L) {
                val elapsed by produceState(0L, skydive.startedAt) {
                    while (true) {
                        value = (SystemClock.uptimeMillis() - skydive.startedAt) / 1000
                        delay(1000)
                    }
                }
                BasicText("%d:%02d".format(elapsed / 60, elapsed % 60), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
            Spacer(Modifier.weight(1f, fill = false))
            BracketAction(stringResource(R.string.skydive_stop), Palette.red) { skydive.stop() }
        }
        val shown = if (open) skydive.lines.takeLast(OPEN_LINES) else skydive.lines.takeLast(1)
        for ((user, text) in shown) {
            BasicText(
                text.trim(),
                style = Mono.copy(color = if (user) Palette.muted else Palette.foreground, fontSize = TextSize.Small),
                maxLines = if (open) 4 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        skydive.review?.let { label ->
            BasicText(stringResource(R.string.skydive_review, label), style = Mono.copy(fontSize = TextSize.Small))
            Row {
                BracketAction(stringResource(R.string.skydive_go_ahead), Palette.accent) { skydive.answerReview(true) }
                BracketAction(stringResource(R.string.skydive_cancel), Palette.muted) { skydive.answerReview(false) }
            }
        }
    }
}

@Composable
fun SkydivePointer(
    width: Dp,
    height: Dp,
    label: String?,
) {
    val pulse = rememberInfiniteTransition(label = "pointer")
    val grow by pulse.animateFloat(1f, 1.12f, infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse), label = "grow")
    val fade by pulse.animateFloat(1f, 0.55f, infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse), label = "fade")
    val shape = LauncherStyle.shape(12.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(width, height)
                .scale(grow)
                .alpha(fade)
                .border(4.dp, Palette.accent, shape)
                .background(Palette.accent.copy(alpha = 0.12f), shape),
        )
        label?.let {
            BasicText(
                it,
                Modifier.padding(top = 6.dp).background(Palette.accent, LauncherStyle.shape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                style = Mono.copy(color = Palette.background, fontSize = TextSize.Small),
            )
        }
    }
}

private val PILL_WIDTH = 300.dp
private const val OPEN_LINES = 6
private const val PULSE_MS = 600
