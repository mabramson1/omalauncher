package dev.omalauncher.ui.voice

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Skydive
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkydivePill(
    skydive: Skydive,
    onDrag: (Float, Float) -> Unit,
    onSized: (Int, Int) -> Unit,
    onDropped: () -> Unit,
    onType: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val drag by rememberUpdatedState(onDrag)
    val dropped by rememberUpdatedState(onDropped)
    val shape = LauncherStyle.shape(16.dp)
    val state =
        when {
            skydive.muted && !skydive.typed -> stringResource(R.string.skydive_muted)
            skydive.goesOn && skydive.state == Skydive.State.Listening -> stringResource(if (skydive.typed) R.string.skydive_state_goes_on_typed else R.string.skydive_state_goes_on)
            skydive.typed && skydive.state == Skydive.State.Listening -> stringResource(R.string.skydive_typed)
            skydive.state == Skydive.State.Connecting -> stringResource(R.string.skydive_connecting)
            skydive.state == Skydive.State.Listening -> stringResource(R.string.skydive_listening)
            skydive.state == Skydive.State.Speaking -> stringResource(R.string.skydive_speaking)
            skydive.state == Skydive.State.Acting -> stringResource(R.string.skydive_acting)
            else -> ""
        }
    val dot =
        when {
            skydive.muted && !skydive.typed -> Palette.muted
            skydive.goesOn || skydive.state == Skydive.State.Acting -> Palette.accent
            skydive.state == Skydive.State.Speaking || skydive.typed -> Palette.green
            else -> Palette.red
        }
    Column(
        Modifier
            .onSizeChanged { onSized(it.width, it.height) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUp() || !change.pressed) break
                        val moved = change.position - down.position
                        change.consume()
                        drag(moved.x, moved.y)
                    }
                    dropped()
                }
            }.widthIn(max = PILL_WIDTH)
            .background(Palette.background.copy(alpha = 0.92f), shape)
            .border(1.dp, Palette.muted.copy(alpha = 0.4f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.clickable { open = !open }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(dot, LauncherStyle.shape(4.dp)))
                if (open) BasicText(state, style = Mono.copy(fontSize = TextSize.Small))
                if (skydive.startedAt > 0L) {
                    val elapsed by produceState(0L, skydive.startedAt) {
                        while (true) {
                            value = (SystemClock.uptimeMillis() - skydive.startedAt) / 1000
                            delay(1000)
                        }
                    }
                    BasicText("%d:%02d".format(elapsed / 60, elapsed % 60), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                    if (skydive.spentNow >= ONE_CENT) BasicText(stringResource(R.string.skydive_spent, skydive.spentNow), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                }
            }
            BracketAction(stringResource(R.string.skydive_stop), Palette.red) { skydive.stop() }
            if (skydive.typed && !open && skydive.state == Skydive.State.Listening) BracketAction(stringResource(R.string.skydive_type), Palette.accent, onClick = onType)
        }
        if (open || (skydive.alone && skydive.review == null)) {
            for ((user, text) in skydive.lines.takeLast(if (open) OPEN_LINES else 1)) {
                BasicText(
                    text.trim(),
                    style = Mono.copy(color = if (user) Palette.muted else Palette.foreground, fontSize = TextSize.Small),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (open) {
            FlowRow {
                if (!skydive.typed || skydive.hearsItself) BracketAction(stringResource(if (skydive.muted) R.string.skydive_unmute else R.string.skydive_mute), Palette.accent) { skydive.mute(!skydive.muted) }
                BracketAction(stringResource(R.string.skydive_type), Palette.accent, onClick = onType)
            }
        }
        skydive.review?.let { label ->
            BasicText(skydive.reviewAbout?.let { stringResource(R.string.skydive_quick_ask, it) } ?: stringResource(R.string.skydive_review, label), style = Mono.copy(fontSize = TextSize.Small))
            Row {
                BracketAction(stringResource(R.string.skydive_go_ahead), Palette.accent) { skydive.answerReview(true) }
                BracketAction(stringResource(R.string.skydive_cancel), Palette.muted) { skydive.answerReview(false) }
            }
        }
    }
}

private val PILL_WIDTH = 300.dp
private const val OPEN_LINES = 6
private const val ONE_CENT = 0.01
