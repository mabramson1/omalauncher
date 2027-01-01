package dev.omalauncher.ui.voice

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.system.Haptics
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.voice.Dictating

internal interface KeyboardKeys {
    fun back()

    fun undo()

    fun space()

    fun delete(word: Boolean)

    fun enter()

    fun settings()
}

@Composable
internal fun KeyboardPanel(
    dictating: Dictating,
    words: Boolean,
    keys: KeyboardKeys,
) = Column(
    Modifier.fillMaxWidth().background(Palette.background).navigationBarsPadding().padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Column(Modifier.fillMaxWidth().height(PANEL), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        val lacks = dictating.lacks
        val problem =
            when {
                !words -> R.string.voice_keyboard_not_here
                lacks == Dictating.Lacks.Model -> R.string.voice_keyboard_no_model
                lacks == Dictating.Lacks.Microphone -> R.string.voice_keyboard_no_microphone
                else -> null
            }
        if (problem != null) {
            Line(stringResource(problem), lines = 3)
            if (words) BracketAction(stringResource(R.string.voice_keyboard_settings), Palette.accent, onClick = keys::settings)
        } else {
            Line(dictating.trying.ifEmpty { dictating.error ?: stringResource(if (dictating.listening) R.string.voice_keyboard_listening else R.string.voice_keyboard_resting) }, lines = 2)
            Microphone(dictating, 64.dp)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Key("abc", stringResource(R.string.voice_keyboard_back), Modifier.weight(1f), onClick = keys::back)
        Key("↶", stringResource(R.string.voice_keyboard_undo), Modifier.weight(1f), onClick = keys::undo)
        Key("␣", stringResource(R.string.voice_keyboard_space), Modifier.weight(2f), onClick = keys::space)
        Key("⌫", stringResource(R.string.voice_keyboard_delete), Modifier.weight(1f), onHold = { keys.delete(word = true) }) { keys.delete(word = false) }
        Key("⏎", stringResource(R.string.voice_keyboard_enter), Modifier.weight(1f), onClick = keys::enter)
    }
}

private val PANEL = 148.dp

@Composable
private fun Line(
    text: String,
    lines: Int,
) = BasicText(
    text,
    Modifier.padding(horizontal = 16.dp),
    style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item, textAlign = TextAlign.Center),
    maxLines = lines,
    overflow = TextOverflow.StartEllipsis,
)

@Composable
internal fun Microphone(
    dictating: Dictating,
    side: Dp,
) {
    val view = LocalView.current
    val on = dictating.listening
    val label = stringResource(if (on) R.string.voice_keyboard_stop else R.string.voice_keyboard_talk)
    Box(
        Modifier
            .size(side)
            .clip(CircleShape)
            .background(if (on) Palette.accent.copy(alpha = 0.2f + 0.5f * dictating.level) else Palette.background)
            .border(if (on) 2.dp else 1.dp, if (on) Palette.accent else Palette.muted, CircleShape)
            .semantics { contentDescription = label }
            .combinedClickable(role = Role.Button) {
                Haptics.perform(view, HapticFeedbackConstants.CONTEXT_CLICK)
                dictating.toggle()
            },
        contentAlignment = Alignment.Center,
    ) { MicIcon(if (on) Palette.foreground else Palette.accent) }
}

@Composable
private fun Key(
    sign: String,
    name: String,
    modifier: Modifier,
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    Box(
        modifier
            .height(46.dp)
            .clip(LauncherStyle.shape(8.dp))
            .background(Palette.foreground.copy(alpha = 0.1f))
            .semantics { contentDescription = name }
            .combinedClickable(role = Role.Button, onLongClick = onHold) {
                Haptics.perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { BasicText(sign, style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item)) }
}
