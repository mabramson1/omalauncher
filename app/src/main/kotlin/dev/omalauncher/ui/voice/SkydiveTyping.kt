package dev.omalauncher.ui.voice

import dev.omalauncher.ui.laysOutTextBeforeKeys
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize

@Composable
fun SkydiveTyping(
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    fun send() {
        if (text.isNotBlank()) onSend(text)
    }
    DialogFrame(onDismiss, start = focus) {
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            textStyle = Mono.copy(fontSize = TextSize.Item),
            cursorBrush = SolidColor(Palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            decorationBox = { inner ->
                if (text.isEmpty()) BasicText(stringResource(R.string.skydive_type_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item))
                inner()
            },
            modifier = Modifier.laysOutTextBeforeKeys().fillMaxWidth().focusRequester(focus).clip(LauncherStyle.shape(8.dp)).background(Palette.background).padding(horizontal = 10.dp, vertical = 10.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.skydive_cancel), Palette.muted, onClick = onDismiss)
            BracketAction(stringResource(R.string.skydive_type_send), Palette.accent, onClick = ::send)
        }
    }
}
