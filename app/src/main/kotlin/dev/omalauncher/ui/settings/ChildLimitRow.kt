package dev.omalauncher.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.system.ChildLimit
import dev.omalauncher.system.ChildLimit.State
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.landsOn

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChildLimitRow(limit: ChildLimit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(limit.read()) }
    var refused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(limit) {
        state = limit.read()
        onPauseOrDispose {}
    }
    if (state == State.None) return

    fun change(how: () -> Boolean) {
        refused = !how()
        state = limit.read()
    }
    val lifted = state == State.Lifted
    val developer = developerOptionsOn(context)
    Column(Modifier.landsOn(stringResource(R.string.child_limit_title)).card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.child_limit_title), style = Mono.copy(fontSize = TextSize.Item))
        Note(stringResource(if (lifted) R.string.child_limit_lifted else R.string.child_limit_on), if (lifted) Palette.green else Palette.accent)
        Note(stringResource(if (lifted) R.string.child_limit_lifted_how else R.string.child_limit_on_how))
        if (!lifted) limit.last?.let { Note(stringResource(R.string.child_limit_killed, it.what, ago(it.at)), Palette.red) }
        if (refused) Note(stringResource(R.string.child_limit_refused), Palette.red)
        val byHand = !limit.canLift || refused
        if (!lifted && byHand) {
            if (!developer) Note(stringResource(R.string.child_limit_developer), Palette.foreground)
            Note(stringResource(R.string.child_limit_by_hand), Palette.foreground)
        }
        FlowRow(Modifier.offset(x = (-8).dp)) {
            if (!lifted && limit.canLift) BracketAction(stringResource(R.string.child_limit_lift), Palette.accent) { change(limit::lift) }
            if (lifted && limit.canUndo) BracketAction(stringResource(R.string.child_limit_undo), Palette.muted) { change(limit::undo) }
            if (!lifted && byHand) BracketAction(stringResource(if (developer) R.string.background_open_developer else R.string.background_open_about), Palette.accent) { openDeveloperOptions(context, "disable_phantom_process_monitor") }
        }
    }
}

private fun developerOptionsOn(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

private fun openDeveloperOptions(
    context: Context,
    row: String,
) {
    val on = developerOptionsOn(context)
    val page = if (on) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS else Settings.ACTION_DEVICE_INFO_SETTINGS
    val intent = Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    if (on) intent.putExtra(ROW, row).putExtra(ROWS, Bundle().apply { putString(ROW, row) })
    runCatching { context.startActivity(intent) }
}

@Composable
private fun Note(
    text: String,
    color: Color = Palette.muted,
) = BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small))

private const val ROW = ":settings:fragment_args_key"
private const val ROWS = ":settings:show_fragment_args"
