package dev.omalauncher.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Skydive
import dev.omalauncher.skydive.RouteStep
import dev.omalauncher.skydive.Spot
import dev.omalauncher.Watcher
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.laysOutTextBeforeKeys

@Composable
internal fun WatcherPill(
    watcher: Watcher,
    onDrag: (Float, Float) -> Unit,
    onCancel: () -> Unit,
) {
    val drag by rememberUpdatedState(onDrag)
    val shape = LauncherStyle.shape(16.dp)
    Column(
        Modifier
            .pointerInput(Unit) {
                detectDragGestures { change, by ->
                    change.consume()
                    drag(by.x, by.y)
                }
            }.widthIn(max = 280.dp)
            .background(Palette.background.copy(alpha = 0.92f), shape)
            .border(1.dp, Palette.accent.copy(alpha = 0.6f), shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        val steps = watcher.steps
        BasicText(stringResource(R.string.skydive_watching, steps.size), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small))
        BasicText(
            when {
                watcher.over -> stringResource(R.string.skydive_watching_secret)
                steps.isEmpty() -> stringResource(R.string.skydive_watching_start)
                else -> said(steps.last())
            },
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (watcher.missed > 0) BasicText(stringResource(R.string.skydive_watching_missed, watcher.missed), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
        Row(Modifier.offset(x = (-8).dp)) {
            BracketAction(stringResource(R.string.skydive_watching_done), Palette.green) { watcher.finish() }
            BracketAction(stringResource(R.string.skydive_cancel), Palette.muted, onClick = onCancel)
        }
    }
}

@Composable
private fun said(step: RouteStep): String {
    if (step.sight != null) return stringResource(if (step.words[0] == "hold") R.string.skydive_shown_held_picture else R.string.skydive_shown_tapped_picture)
    return Spot.shown(step.words).filterIndexed { i, w -> i == 0 || w != "text" }.joinToString(" ")
}

@Composable
internal fun ShownTask(
    shown: Skydive.Shown,
    onDrop: () -> Unit,
    onKeep: (String, List<RouteStep>) -> Unit,
) {
    var name by remember { mutableStateOf(shown.name) }
    val steps = remember { mutableStateListOf<RouteStep>().apply { addAll(shown.steps) } }
    val focus = remember { FocusRequester() }

    fun keep() {
        if (name.isNotBlank() && steps.isNotEmpty()) onKeep(name, steps.toList())
    }
    DialogFrame({}, start = focus) {
        BasicText(stringResource(R.string.skydive_shown_title), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
        BasicTextField(
            value = name,
            onValueChange = { name = it },
            textStyle = Mono.copy(fontSize = TextSize.Item),
            cursorBrush = SolidColor(Palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keep() }),
            decorationBox = { inner ->
                if (name.isEmpty()) BasicText(stringResource(R.string.skydive_shown_name), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item))
                inner()
            },
            modifier = Modifier.laysOutTextBeforeKeys().fillMaxWidth().focusRequester(focus).clip(LauncherStyle.shape(8.dp)).background(Palette.background).padding(horizontal = 10.dp, vertical = 10.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.skydive_shown_drop), Palette.muted, onClick = onDrop)
            BracketAction(stringResource(R.string.skydive_shown_keep), if (name.isBlank() || steps.isEmpty()) Palette.muted else Palette.accent, onClick = ::keep)
        }
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((i, step) in steps.withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("${i + 1}. ${said(step)}", Modifier.weight(1f), style = Mono.copy(fontSize = TextSize.Small), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BracketAction(stringResource(R.string.skydive_shown_remove), Palette.muted) { steps.removeAt(i) }
                }
            }
        }
        BasicText(stringResource(if (shown.endsAtSecret) R.string.skydive_shown_secret else R.string.skydive_shown_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
    }
}
