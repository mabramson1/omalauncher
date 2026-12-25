package dev.omalauncher.ui.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import dev.omalauncher.hidden.HiddenTest
import dev.omalauncher.hidden.HiddenTest.Part
import dev.omalauncher.hidden.HiddenTest.Step
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun HiddenTestScreen(
    test: HiddenTest,
    start: () -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().background(Palette.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(stringResource(R.string.hidden_title), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
        when (test.step) {
            Step.Idle -> {
                Note(stringResource(R.string.hidden_about))
                Note(stringResource(R.string.hidden_harmless))
                if (!ScreenAgent.on) Note(stringResource(R.string.hidden_needs_access), Palette.red)
            }

            Step.Pair -> Pairing(context)

            Step.Entering -> Note(stringResource(R.string.hidden_pairing), Palette.accent)

            Step.Running -> Note(stringResource(R.string.hidden_running), Palette.foreground)

            Step.Done -> Unit
        }
        test.trouble?.let { Note(it, Palette.red) }
        for (r in test.results) ResultRow(r)
        test.now?.let { Note(stringResource(R.string.skydive_test_now, stringResource(name(it))), Palette.muted) }
        if (test.step == Step.Running) test.live?.let { Picture(it.asImageBitmap(), stringResource(R.string.hidden_live)) }
        if (test.step == Step.Done) for ((of, picture) in test.pictures) Picture(picture.asImageBitmap(), of)
        Row(Modifier.offset(x = (-8).dp)) {
            when (test.step) {
                Step.Idle -> if (ScreenAgent.on) BracketAction(stringResource(R.string.hidden_start), Palette.accent, onClick = start)

                Step.Done -> {
                    BracketAction(stringResource(R.string.skydive_log_share), Palette.accent) { shareText(context, "background-screen.txt", test.report()) }
                    BracketAction(stringResource(R.string.check_up_again), Palette.accent, onClick = start)
                }

                else -> BracketAction(stringResource(R.string.voice_stop), Palette.red) { test.stop() }
            }
            BracketAction(stringResource(R.string.check_up_close), Palette.muted, onClick = close)
        }
    }
}

@Composable
private fun Pairing(context: Context) {
    Note(stringResource(R.string.hidden_pair_why), Palette.foreground)
    if (Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 0) {
        Note(stringResource(R.string.hidden_pair_developer), Palette.foreground)
        BracketAction(stringResource(R.string.hidden_open_about), Palette.accent, Modifier.offset(x = (-8).dp)) { open(context, Settings.ACTION_DEVICE_INFO_SETTINGS) }
    }
    Note(stringResource(R.string.hidden_pair_wifi), Palette.foreground)
    Note(stringResource(R.string.hidden_pair_wireless), Palette.foreground)
    Note(stringResource(R.string.hidden_pair_network), Palette.foreground)
    Note(stringResource(R.string.hidden_pair_code), Palette.foreground)
    BracketAction(stringResource(R.string.hidden_open_developer), Palette.accent, Modifier.offset(x = (-8).dp)) { open(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "toggle_adb_wireless") }
}

private fun open(
    context: Context,
    page: String,
    row: String? = null,
) {
    val intent = Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    if (row != null) intent.putExtra(ROW, row).putExtra(ROWS, Bundle().apply { putString(ROW, row) })
    runCatching { context.startActivity(intent) }
}

private const val ROW = ":settings:fragment_args_key"
private const val ROWS = ":settings:show_fragment_args"

@Composable
private fun Picture(
    of: androidx.compose.ui.graphics.ImageBitmap,
    label: String,
) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Note(label)
    Image(of, label, Modifier.height(360.dp).border(1.dp, Palette.muted))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ResultRow(r: HiddenTest.Result) =
    Column {
        val color = if (r.good == null) Palette.muted else if (r.good) Palette.green else Palette.red
        BasicText("${if (r.good == null) "·" else if (r.good) "✓" else "✗"} ${stringResource(name(r.part))}", style = Mono.copy(color = color, fontSize = TextSize.Item))
        Note(listOfNotNull(stringResource(R.string.skydive_test_took, r.ms / 1000f).takeIf { r.good != null }, r.detail.takeIf { it.isNotEmpty() && r.good != true }).joinToString(" · "))
    }

@Composable
private fun Note(
    text: String,
    color: Color = Palette.muted,
) = BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small))

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun name(part: Part) =
    when (part) {
        Part.LetIn -> R.string.hidden_part_let_in
        Part.Screen -> R.string.hidden_part_screen
        Part.ChromeOpens -> R.string.hidden_part_chrome_opens
        Part.ChromeReads -> R.string.hidden_part_chrome_reads
        Part.ChromeTaps -> R.string.hidden_part_chrome_taps
        Part.ChromeTypes -> R.string.hidden_part_chrome_types
        Part.XOpens -> R.string.hidden_part_x_opens
        Part.XReads -> R.string.hidden_part_x_reads
        Part.XScrolls -> R.string.hidden_part_x_scrolls
        Part.XTaps -> R.string.hidden_part_x_taps
        Part.Yours -> R.string.hidden_part_yours
        Part.TakeOver -> R.string.hidden_part_take_over
    }
