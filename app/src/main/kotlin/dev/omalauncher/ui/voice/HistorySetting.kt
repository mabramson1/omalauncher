package dev.omalauncher.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.linux.ScreenTasks
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.voice.TaskHistory
import dev.omalauncher.voice.VoiceSession
import java.util.Locale

@Composable
internal fun HistorySetting(
    session: VoiceSession,
    tasks: ScreenTasks?,
) {
    val runs = session.history.runs
    var saved by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (runs.isEmpty()) BasicText(stringResource(R.string.voice_history_none), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        for (run in runs.take(SHOWN)) {
            Column {
                BasicText(run.asked, style = Mono.copy(fontSize = TextSize.Small), maxLines = 2, overflow = TextOverflow.Ellipsis)
                val outcome =
                    stringResource(
                        when (run.outcome) {
                            TaskHistory.Outcome.Done -> R.string.voice_history_done
                            TaskHistory.Outcome.Stopped -> R.string.voice_history_stopped
                            TaskHistory.Outcome.Failed -> R.string.voice_history_failed
                        },
                    )
                val took = String.format(Locale.ROOT, "%d:%02d", run.ms / 60_000, run.ms / 1000 % 60)
                BasicText(stringResource(R.string.voice_history_line, run.agent, took, run.steps, outcome), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                Row(Modifier.offset(x = (-8).dp)) {
                    BracketAction(stringResource(R.string.voice_history_again), Palette.accent) { session.ask(run.asked) }
                    if (tasks != null && run.trail.isNotEmpty()) {
                        BracketAction(stringResource(R.string.voice_history_save), Palette.accent) {
                            val name = taskName(run.asked)
                            if (name != null && tasks.save(name, run.trail)) saved = name
                        }
                    }
                }
            }
        }
        saved?.let { BasicText(stringResource(R.string.voice_history_saved, it), style = Mono.copy(color = Palette.green, fontSize = TextSize.Small)) }
        if (runs.isNotEmpty()) BracketAction(stringResource(R.string.voice_history_clear), Palette.red, Modifier.offset(x = (-8).dp)) { session.history.clear() }
    }
}

internal fun taskName(asked: String): String? =
    asked
        .replace(Regex("[^\\p{L}\\p{N} _-]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(MAX_NAME)
        .trim()
        .takeIf(ScreenTasks::valid)

private const val SHOWN = 10
private const val MAX_NAME = 40
