package dev.omalauncher.ui.settings

import dev.omalauncher.ui.laysOutTextBeforeKeys
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.home.AppChoiceDialog

internal enum class ActionKind(
    val prefix: String,
    @StringRes val label: Int,
    @StringRes val hint: Int?,
) {
    App("app:", R.string.action_app, null),
    Background("agent:", R.string.action_agent_background, R.string.action_agent_hint),
    Terminal("ask:", R.string.action_agent_terminal, R.string.action_agent_hint),
    Task("task:", R.string.action_task, R.string.action_task_hint),
    Remind("notify:", R.string.action_remind, R.string.action_remind_hint),
    Drawer("drawer", R.string.action_drawer, null),
    Voice("voice", R.string.action_voice, null),
    Lock("lock", R.string.action_lock, null),
    Custom("", R.string.action_custom, R.string.routines_then_hint),
    ;

    val takesText get() = hint != null

    companion object {
        fun of(action: String): ActionKind {
            val a = action.trim()
            if (a.isEmpty()) return Background
            return entries.firstOrNull { it != Custom && (if (it.takesText || it == App) a.startsWith(it.prefix) else a == it.prefix) } ?: Custom
        }

        fun text(action: String): String {
            val kind = of(action)
            return if (kind == Custom) action.trim() else action.trim().removePrefix(kind.prefix).trim()
        }

        fun write(
            kind: ActionKind,
            text: String,
        ): String =
            when {
                kind == Custom -> text.trim()
                kind.takesText -> if (text.isBlank()) "" else kind.prefix + " " + text.trim()
                kind == App -> if (text.isBlank()) "" else kind.prefix + text.trim()
                else -> kind.prefix
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionPicker(
    runtime: Runtime,
    action: String,
    onChange: (String) -> Unit,
) {
    var kind by remember { mutableStateOf(ActionKind.of(action)) }
    var text by remember { mutableStateOf(ActionKind.text(action)) }
    var pickingApp by remember { mutableStateOf(false) }

    fun set(
        k: ActionKind,
        t: String,
    ) {
        kind = k
        text = t
        onChange(ActionKind.write(k, t))
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.offset(x = (-8).dp)) {
            for (k in ActionKind.entries) {
                BracketAction(stringResource(k.label), if (k == kind) Palette.green else Palette.accent) {
                    when {
                        k == ActionKind.App -> pickingApp = true
                        k.takesText && kind.takesText && k != ActionKind.Custom && kind != ActionKind.Custom -> set(k, text)
                        k.takesText -> set(k, "")
                        else -> set(k, "")
                    }
                }
            }
        }
        if (kind == ActionKind.App && text.isNotEmpty()) {
            val label = runtime.androidApps.apps.firstOrNull { it.key == text }?.label ?: text
            BasicText(label, style = Mono.copy(fontSize = TextSize.Body))
        }
        if (kind == ActionKind.Task) {
            val saved = remember { runtime.screenTasks.names() }
            FlowRow(Modifier.offset(x = (-8).dp)) {
                for (name in saved) BracketAction(name, if (name == text) Palette.green else Palette.muted) { set(ActionKind.Task, name) }
            }
        }
        kind.hint?.let { hint ->
            BasicTextField(
                value = text,
                onValueChange = { set(kind, it) },
                textStyle = Mono.copy(fontSize = TextSize.Item),
                cursorBrush = SolidColor(Palette.accent),
                decorationBox = { inner ->
                    if (text.isEmpty()) BasicText(stringResource(hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item))
                    inner()
                },
                modifier = Modifier.laysOutTextBeforeKeys().fillMaxWidth().clip(LauncherStyle.shape(8.dp)).background(Palette.background).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
    if (pickingApp) {
        AppChoiceDialog(runtime, onDismiss = { pickingApp = false }) { app ->
            pickingApp = false
            set(ActionKind.App, app)
        }
    }
}

@Composable
internal fun ActionDialog(
    runtime: Runtime,
    title: String,
    action: String,
    onDismiss: () -> Unit,
    onSet: (String) -> Unit,
) {
    var value by remember { mutableStateOf(action) }
    DialogFrame(onDismiss) {
        BasicText(title, style = Mono.copy(fontSize = TextSize.Title))
        ActionPicker(runtime, value) { value = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.store_cancel), Palette.muted, onClick = onDismiss)
            BracketAction(stringResource(R.string.gestures_set), Palette.accent) { onSet(value) }
        }
    }
}
