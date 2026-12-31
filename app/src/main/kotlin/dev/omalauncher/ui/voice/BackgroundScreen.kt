package dev.omalauncher.ui.voice

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.omalauncher.R
import dev.omalauncher.hidden.Background
import dev.omalauncher.hidden.Background.Asks
import dev.omalauncher.hidden.Background.Phase
import dev.omalauncher.hidden.HiddenDoor
import dev.omalauncher.hidden.HiddenDoor.Need
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun BackgroundScreen(
    background: Background,
    close: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(Palette.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(stringResource(R.string.background_title), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
        if (background.goal.isNotEmpty() && background.phase != Phase.Off) BasicText(background.goal, style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item))
        when (background.phase) {
            Phase.Off -> {
                Note(stringResource(R.string.background_about))
                if (!background.door.paired) Note(stringResource(R.string.background_not_paired), Palette.foreground)
            }
            Phase.Setup -> SettingUp(background.door, background.need)
            Phase.Starting -> Note(stringResource(R.string.background_state_starting), Palette.accent)
            Phase.Working -> Note(stringResource(R.string.background_state_working), Palette.accent)
            Phase.Held -> Note(stringResource(R.string.background_state_held, background.heldFor), Palette.accent)
            Phase.Asking -> background.question?.let { q -> Asking(q) { background.answer(it, q.id) } }
            Phase.Done -> Note(background.said, Palette.green)
            Phase.Stuck -> Note(background.said, Palette.red)
        }
        if (background.hasScreen) Live(background)
        for (step in background.steps.takeLast(STEPS)) Note("· $step")
        FlowRow(Modifier.offset(x = (-8).dp)) {
            if (background.phase == Phase.Off && !background.door.paired) BracketAction(stringResource(R.string.background_set_up), Palette.accent) { background.setUp() }
            if (background.hasScreen) {
                BracketAction(stringResource(if (background.working) R.string.background_take_over else R.string.background_bring), Palette.accent) {
                    background.takeOver()
                    close()
                }
            }
            if (background.working) BracketAction(stringResource(R.string.skydive_stop), Palette.red) { background.stop() }
            BracketAction(stringResource(R.string.background_close), Palette.muted, onClick = close)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun glimpses(
    background: Background,
    shows: () -> Boolean,
): Bitmap? {
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    val inSight by rememberUpdatedState(shows)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(background) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (inSight()) background.glimpse()?.let { picture = it }
                delay(LIVE_MS)
            }
        }
    }
    return picture
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Live(background: Background) {
    glimpses(background, shows = { true })?.let { Image(it.asImageBitmap(), stringResource(R.string.background_live), Modifier.heightIn(max = 520.dp).border(1.dp, Palette.muted)) }
}

@OptIn(ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Asking(
    q: Background.Question,
    answer: (String) -> Unit,
) {
    BasicText(q.text, style = Mono.copy(color = (Palette.named("yellow") ?: Palette.accent), fontSize = TextSize.Item))
    if (q.asks == Asks.Words) {
        val typed = rememberTextFieldState()
        BasicTextField(
            state = typed,
            textStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Body),
            cursorBrush = SolidColor(Palette.accent),
            modifier = Modifier.fillMaxWidth().border(1.dp, Palette.muted, LauncherStyle.shape(6.dp)).padding(8.dp),
        )
        BracketAction(stringResource(R.string.background_answer), Palette.accent, Modifier.offset(x = (-8).dp)) { if (typed.text.isNotBlank()) answer(typed.text.toString()) }
        return
    }
    FlowRow(Modifier.offset(x = (-8).dp)) {
        BracketAction(stringResource(R.string.background_yes), Palette.accent) { answer(Background.YES) }
        if (q.asks == Asks.App) BracketAction(stringResource(R.string.background_always), Palette.foreground) { answer(Background.ALWAYS) }
        BracketAction(stringResource(R.string.background_no), Palette.muted) { answer(Background.NO) }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun SettingUp(
    door: HiddenDoor,
    need: Need?,
) {
    val context = LocalContext.current
    if (door.entering) return Note(stringResource(R.string.background_pairing), Palette.accent)
    when (need) {
        Need.WiFi -> Note(stringResource(R.string.background_need_wifi), Palette.foreground)
        Need.WirelessDebugging -> {
            Note(stringResource(R.string.background_need_debugging), Palette.foreground)
            Developer(context)
        }
        Need.Pairing -> {
            Note(stringResource(R.string.background_pair_why), Palette.foreground)
            if (Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 0) {
                Note(stringResource(R.string.background_pair_developer), Palette.foreground)
                BracketAction(stringResource(R.string.background_open_about), Palette.accent, Modifier.offset(x = (-8).dp)) { open(context, Settings.ACTION_DEVICE_INFO_SETTINGS) }
            }
            for (step in listOf(R.string.background_pair_wifi, R.string.background_pair_wireless, R.string.background_pair_network, R.string.background_pair_code)) Note(stringResource(step), Palette.foreground)
            Developer(context)
        }
        null -> Note(stringResource(R.string.background_state_starting), Palette.accent)
    }
    door.trouble?.let { Note(it, Palette.red) }
}

@Composable
internal fun Developer(context: Context) =
    BracketAction(stringResource(R.string.background_open_developer), Palette.accent, Modifier.offset(x = (-8).dp)) { open(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "toggle_adb_wireless") }

private fun open(
    context: Context,
    page: String,
    row: String? = null,
) {
    val intent = Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    if (row != null) intent.putExtra(ROW, row).putExtra(ROWS, Bundle().apply { putString(ROW, row) })
    runCatching { context.startActivity(intent) }
}

@Composable
private fun Note(
    text: String,
    color: Color = Palette.muted,
) = BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small))

private const val ROW = ":settings:fragment_args_key"
private const val ROWS = ":settings:show_fragment_args"
private const val STEPS = 8
private const val LIVE_MS = 350L
