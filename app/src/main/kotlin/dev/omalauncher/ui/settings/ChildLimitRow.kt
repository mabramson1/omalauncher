package dev.omalauncher.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card

@Composable
internal fun ChildLimitRow(limit: ChildLimit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(limit.read()) }
    LifecycleResumeEffect(limit) {
        state = limit.read()
        onPauseOrDispose {}
    }
    if (state == ChildLimit.State.None) return
    val lifted = state == ChildLimit.State.Lifted
    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.child_limit_title), style = Mono.copy(fontSize = TextSize.Item))
        Note(stringResource(if (lifted) R.string.child_limit_lifted else R.string.child_limit_on), if (lifted) Palette.green else Palette.muted)
        if (lifted) return@Column
        limit.killed?.let { Note(stringResource(R.string.child_limit_killed, it), Palette.red) }
        when (limit.lifts) {
            ChildLimit.Lifts.Nowhere -> {}
            ChildLimit.Lifts.FromAComputer -> {
                Note(stringResource(R.string.child_limit_computer))
                Note(ChildLimit.LIFT_COMMAND, Palette.foreground)
            }
            ChildLimit.Lifts.InDeveloperOptions -> {
                if (!developerOptionsOn(context)) Note(stringResource(R.string.child_limit_developer))
                Note(stringResource(R.string.child_limit_how))
                BracketAction(stringResource(R.string.settings_android), Palette.accent, Modifier.offset(x = (-8).dp)) { openSwitch(context) }
            }
        }
    }
}

@Composable
private fun Note(
    text: String,
    color: Color = Palette.muted,
) = BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small))

private fun developerOptionsOn(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

private fun openSwitch(context: Context) {
    val page = if (developerOptionsOn(context)) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS else Settings.ACTION_DEVICE_INFO_SETTINGS
    val intent =
        Intent(page)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(SCROLL_TO, SWITCH)
            .putExtra(FRAGMENT_ARGUMENTS, Bundle().apply { putString(SCROLL_TO, SWITCH) })
    runCatching { context.startActivity(intent) }
}

private const val SCROLL_TO = ":settings:fragment_args_key"
private const val FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
private const val SWITCH = "disable_phantom_process_monitor"
