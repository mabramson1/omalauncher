package dev.omalauncher.ui.voice

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dev.omalauncher.R
import dev.omalauncher.Skydive
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SkydiveSetting(skydive: Skydive) {
    val context = LocalContext.current
    val typed = rememberTextFieldState()
    Column {
        BasicText(stringResource(if (skydive.hasKey) R.string.skydive_key_saved else R.string.skydive_key_none), style = Mono.copy(color = if (skydive.hasKey) Palette.green else Palette.muted, fontSize = TextSize.Small))
        if (!skydive.hasKey) {
            BasicSecureTextField(
                state = typed,
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                textStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Small),
                cursorBrush = SolidColor(Palette.accent),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).border(1.dp, Palette.muted, LauncherStyle.shape(6.dp)).padding(8.dp),
            )
        }
        Row(Modifier.offset(x = (-8).dp)) {
            if (skydive.hasKey) {
                BracketAction(stringResource(R.string.skydive_key_check), Palette.accent) { if (!skydive.checking) skydive.checkKey() }
                BracketAction(stringResource(R.string.skydive_key_forget), Palette.muted) { skydive.forgetKey() }
            } else {
                BracketAction(stringResource(R.string.skydive_key_save), Palette.accent) {
                    skydive.saveKey(typed.text.toString())
                    typed.clearText()
                }
                BracketAction(stringResource(R.string.skydive_key_get), Palette.muted) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, KEY_PAGE.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        if (skydive.checking) BasicText(stringResource(R.string.skydive_key_checking), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        skydive.keyCheck?.let { (ok, said) -> BasicText(said, style = Mono.copy(color = if (ok) Palette.green else Palette.red, fontSize = TextSize.Small)) }
        skydive.error?.let { BasicText(it, style = Mono.copy(color = Palette.red, fontSize = TextSize.Small)) }
        val used = skydive.usage
        BasicText(
            if (used.listenedMs == 0L && used.frames == 0L) {
                stringResource(R.string.skydive_usage_none)
            } else {
                stringResource(R.string.skydive_usage, used.listenedMs / 60_000, used.frames, used.spokeMs / 60_000, used.dollars)
            },
            Modifier.padding(top = 8.dp),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        BasicText(stringResource(R.string.skydive_bubble_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(stringResource(R.string.skydive_voice), Modifier.padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        FlowRow {
            Chip(stringResource(R.string.skydive_voice_default), if (skydive.voice == null) Palette.accent else Palette.muted) { skydive.useVoice(null) }
            for (v in Skydive.VOICES) Chip(v, if (skydive.voice == v) Palette.accent else Palette.muted) { skydive.useVoice(v) }
        }
        BasicText(stringResource(R.string.skydive_language), Modifier.padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row {
            Chip(stringResource(R.string.style_on), if (skydive.matchLanguage) Palette.accent else Palette.muted) { skydive.useLanguage(true) }
            Chip(stringResource(R.string.style_off), if (skydive.matchLanguage) Palette.muted else Palette.accent) { skydive.useLanguage(false) }
        }
        BasicText(stringResource(R.string.skydive_language_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(stringResource(R.string.skydive_any_app), Modifier.padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row {
            Chip(stringResource(R.string.style_on), if (skydive.anyApp) Palette.accent else Palette.muted) { skydive.useAnyApp(true) }
            Chip(stringResource(R.string.style_off), if (skydive.anyApp) Palette.muted else Palette.accent) { skydive.useAnyApp(false) }
        }
        BasicText(stringResource(R.string.skydive_any_app_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        if (skydive.hasLog) {
            Row(Modifier.offset(x = (-8).dp).padding(top = 8.dp)) { BracketAction(stringResource(R.string.skydive_log_share), Palette.accent) { shareLog(context, skydive) } }
            BasicText(stringResource(R.string.skydive_log_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        }
    }
}

private fun shareLog(
    context: Context,
    skydive: Skydive,
) {
    val file = skydive.sharedLog() ?: return
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private const val KEY_PAGE = "https://aistudio.google.com/apikey"
