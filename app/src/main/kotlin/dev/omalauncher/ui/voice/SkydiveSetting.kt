package dev.omalauncher.ui.voice

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.widget.Toast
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import dev.omalauncher.Skydive
import dev.omalauncher.hidden.Background
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.landsOn
import dev.omalauncher.voice.ParakeetModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SkydiveSetting(
    skydive: Skydive,
    background: Background?,
    onButton: (task: String) -> Unit,
) {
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
        if (skydive.hasKey) {
            var testing by remember { mutableStateOf(false) }
            BracketAction(stringResource(R.string.skydive_test), Palette.accent, Modifier.offset(x = (-8).dp)) { testing = skydive.state == Skydive.State.Off }
            if (testing) SkydiveTest(skydive) { testing = false }
        }
        if (background != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            BasicText(stringResource(R.string.background_row), Modifier.landsOn(stringResource(R.string.background_row)).padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            BracketAction(stringResource(if (background.door.paired) R.string.background_open else R.string.background_set_up), Palette.accent, Modifier.offset(x = (-8).dp)) {
                background.show()
                if (!background.door.paired) background.setUp()
            }
        }
        KeenEars()
        val used = skydive.usage
        BasicText(
            if (used.listenedMs == 0L && used.frames == 0L && used.dollars == 0.0) {
                stringResource(R.string.skydive_usage_none)
            } else {
                stringResource(R.string.skydive_usage, used.dollars, used.listenedMs / 60_000)
            },
            Modifier.padding(top = 8.dp),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        BasicText(stringResource(R.string.skydive_limit), Modifier.landsOn(stringResource(R.string.skydive_limit)).padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row {
            for (most in Skydive.LIMITS) {
                Chip(if (most == 0) stringResource(R.string.skydive_limit_none) else stringResource(R.string.skydive_limit_some, most), if (skydive.limit == most) Palette.accent else Palette.muted) { skydive.limitTo(most) }
            }
        }
        BasicText(stringResource(R.string.skydive_bubble_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(stringResource(R.string.skydive_voice), Modifier.landsOn(stringResource(R.string.skydive_voice)).padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        FlowRow {
            Chip(stringResource(R.string.skydive_voice_default), if (skydive.voice == null) Palette.accent else Palette.muted) { skydive.useVoice(null) }
            for (v in Skydive.VOICES) Chip(v, if (skydive.voice == v) Palette.accent else Palette.muted) { skydive.useVoice(v) }
        }
        BasicText(stringResource(R.string.skydive_answers), Modifier.landsOn(stringResource(R.string.skydive_answers)).padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row {
            Chip(stringResource(R.string.skydive_answers_auto), if (skydive.answers == Skydive.Answers.Auto) Palette.accent else Palette.muted) { skydive.letAnswer(Skydive.Answers.Auto) }
            Chip(stringResource(R.string.skydive_answers_oma), if (skydive.answers == Skydive.Answers.Oma) Palette.accent else Palette.muted) { skydive.letAnswer(Skydive.Answers.Oma) }
            Chip(stringResource(R.string.skydive_chip), if (skydive.answers == Skydive.Answers.Skydive) Palette.accent else Palette.muted) { skydive.letAnswer(Skydive.Answers.Skydive) }
        }
        BasicText(stringResource(ANSWERS.getValue(skydive.answers)), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(stringResource(R.string.skydive_any_app), Modifier.landsOn(stringResource(R.string.skydive_any_app)).padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row {
            Chip(stringResource(R.string.style_on), if (skydive.anyApp) Palette.accent else Palette.muted) { skydive.useAnyApp(true) }
            Chip(stringResource(R.string.style_off), if (skydive.anyApp) Palette.muted else Palette.accent) { skydive.useAnyApp(false) }
        }
        BasicText(stringResource(R.string.skydive_any_app_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        skydive.routes?.let { routes ->
            SkydiveRoutes(
                routes,
                onWatch = { if (skydive.watch("")) ScreenAgent.perform(AccessibilityService.GLOBAL_ACTION_HOME) else Toast.makeText(context, R.string.skydive_no_screen, Toast.LENGTH_LONG).show() },
                onDo = skydive::doNow,
                onButton = { onButton(it.example) },
            )
        }
        if (skydive.hasLog) {
            Row(Modifier.offset(x = (-8).dp).padding(top = 8.dp)) { BracketAction(stringResource(R.string.skydive_log_share), Palette.accent) { skydive.sharedLog()?.let { shareFile(context, it) } } }
            BasicText(stringResource(R.string.skydive_log_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        }
    }
}

private val ANSWERS =
    mapOf(
        Skydive.Answers.Auto to R.string.skydive_answers_auto_hint,
        Skydive.Answers.Oma to R.string.skydive_answers_oma_hint,
        Skydive.Answers.Skydive to R.string.skydive_answers_skydive_hint,
    )

@Composable
private fun KeenEars() {
    val context = LocalContext.current
    val files = ParakeetModel.files
    val locale = LocalConfiguration.current.locales[0]
    files.changes
    if (ParakeetModel.used(context, locale) || !ParakeetModel.speaks(locale)) return
    BasicText(stringResource(R.string.skydive_ears), Modifier.padding(top = 8.dp), style = Mono.copy(color = Palette.named("yellow") ?: Palette.accent, fontSize = TextSize.Small))
    Row(Modifier.offset(x = (-8).dp)) {
        when {
            files.downloading -> BasicText(stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)), Modifier.offset(x = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            files.downloaded(context) -> BracketAction(stringResource(R.string.check_turn_on), Palette.accent) { files.setOn(context, true) }
            else -> BracketAction(stringResource(R.string.check_download, files.size(context, files.size)), Palette.accent) { files.download(context) }
        }
    }
}

internal const val KEY_PAGE = "https://aistudio.google.com/apikey"
