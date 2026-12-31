package dev.omalauncher.ui.home

import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.page.LiveLooks
import dev.omalauncher.page.Trim
import dev.omalauncher.page.jpeg
import dev.omalauncher.skydive.BoxTalk
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.laysOutTextBeforeKeys
import dev.omalauncher.ui.settings.ago
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun AskBox(
    runtime: Runtime,
    state: LauncherState,
) {
    val tile = state.asking ?: return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || tile !is EmbeddedApp) return
    AskDialog(runtime, tile) { state.asking = null }
}

private class Asked(
    val question: String,
    val answer: String,
    val worked: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AskDialog(
    runtime: Runtime,
    tile: EmbeddedApp,
    onDismiss: () -> Unit,
) {
    val label = remember(tile) { tile.hit()?.label.orEmpty() }
    var look by remember(tile) { mutableStateOf(tile.seen()) }
    val talk = remember(tile) { BoxTalk(label) }
    val said = remember(tile) { mutableStateListOf<Asked>() }
    var typed by remember(tile) { mutableStateOf("") }
    var waiting by remember(tile) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tile) { if (look == null) look = tile.pkg?.let { runtime.liveLooks.of(it) }?.let { LiveLooks.Look(tile.dress.trim.visible(it.picture), it.at) } }

    fun ask(question: String) {
        val now = tile.seen() ?: look ?: return
        if (question.isBlank() || waiting != null) return
        look = now
        typed = ""
        waiting = question
        scope.launch {
            val (answer, worked) =
                try {
                    val picture = withContext(Dispatchers.Default) { now.picture.jpeg(PICTURE_QUALITY) }
                    runtime.skydive.askAbout(talk.request(question.trim(), picture, minutesOld = (System.currentTimeMillis() - now.at) / 60_000)) to true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    e.message.orEmpty() to false
                }
            if (worked) talk.answered(question.trim(), answer)
            said += Asked(question, answer, worked)
            waiting = null
        }
    }
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.ask_box_title, label), style = Mono.copy(fontSize = TextSize.Title))
        val shown = look
        if (shown == null) {
            BasicText(stringResource(R.string.ask_box_nothing), style = Mono.copy(color = Palette.muted))
            return@DialogFrame
        }
        Image(shown.picture.asImageBitmap(), label, Modifier.heightIn(max = if (said.isEmpty()) 220.dp else 120.dp).border(1.dp, Palette.border))
        BasicText(
            if (System.currentTimeMillis() - shown.at < 60_000) stringResource(R.string.ask_box_sent) else stringResource(R.string.ask_box_sent_old, ago(shown.at)),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        if (!runtime.skydive.hasKey) {
            BasicText(stringResource(R.string.ask_box_key), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
            return@DialogFrame
        }
        val latest = rememberScrollState()
        LaunchedEffect(said.size, waiting, latest.maxValue) { latest.animateScrollTo(latest.maxValue) }
        if (said.isNotEmpty() || waiting != null) {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(latest), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in said) {
                    BasicText(a.question, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                    SelectionContainer { BasicText(a.answer, style = Mono.copy(color = if (a.worked) Palette.foreground else Palette.red)) }
                }
                waiting?.let {
                    BasicText(it, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                    BasicText(stringResource(R.string.ask_box_looking), style = Mono.copy(color = Palette.accent))
                }
            }
        }
        BasicTextField(
            value = typed,
            onValueChange = { typed = it },
            textStyle = Mono.copy(fontSize = TextSize.Item),
            cursorBrush = SolidColor(Palette.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { ask(typed) }),
            maxLines = 4,
            decorationBox = { inner ->
                if (typed.isEmpty()) BasicText(stringResource(R.string.ask_box_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item))
                inner()
            },
            modifier = Modifier.laysOutTextBeforeKeys().fillMaxWidth().clip(LauncherStyle.shape(12.dp)).background(Palette.background).padding(horizontal = 14.dp, vertical = 12.dp),
        )
        if (said.isEmpty() && waiting == null) {
            FlowRow {
                for (ready in listOf(R.string.ask_box_sum, R.string.ask_box_needs)) {
                    val question = stringResource(ready)
                    BracketAction(question, Palette.accent) { ask(question) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.live_adjust_done), Palette.muted, onClick = onDismiss)
            BracketAction(stringResource(R.string.ask_box_ask), Palette.accent) { ask(typed) }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun EmbeddedApp.seen(): LiveLooks.Look? = picture(PICTURE_EDGE)?.let { whole -> LiveLooks.Look(dress.trim.visible(whole), System.currentTimeMillis()) }

private fun Trim.visible(whole: Bitmap): Bitmap {
    val (left, top) = hidden(whole.width, whole.height)
    val width = (whole.width * (1 - this.left - right)).toInt().coerceIn(1, whole.width - left)
    val height = (whole.height * (1 - this.top - bottom)).toInt().coerceIn(1, whole.height - top)
    return Bitmap.createBitmap(whole, left, top, width, height)
}

private const val PICTURE_EDGE = 1_600
private const val PICTURE_QUALITY = 85
