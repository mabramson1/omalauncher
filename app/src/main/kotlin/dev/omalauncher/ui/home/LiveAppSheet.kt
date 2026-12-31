package dev.omalauncher.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.apps.AppHit
import dev.omalauncher.page.opensLink
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.PanelGap
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextDialog
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.frame
import dev.omalauncher.ui.holdsKeys
import dev.omalauncher.ui.store.Chip
import dev.omalauncher.widgets.cleanLink
import dev.omalauncher.widgets.liveAppValue
import dev.omalauncher.widgets.liveAppWith
import dev.omalauncher.widgets.plainNumber
import dev.omalauncher.widgets.render.TileApp
import dev.omalauncher.widgets.steppedTrim
import dev.omalauncher.widgets.steppedZoom
import kotlin.math.roundToInt

internal class AdjustedApp(
    val file: String,
    val low: Boolean = false,
)

internal fun LauncherState.adjust(
    runtime: Runtime,
    tile: TileApp,
) {
    adjusting = runtime.widgets.fileShowing(tile)?.let(::AdjustedApp)
}

@Composable
internal fun LiveAppSheet(
    runtime: Runtime,
    state: LauncherState,
) {
    val adjusted = state.adjusting ?: return
    key(adjusted) { AdjustSheet(runtime, state, adjusted) { state.adjusting = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdjustSheet(
    runtime: Runtime,
    state: LauncherState,
    adjusted: AdjustedApp,
    onDone: () -> Unit,
) {
    val engine = runtime.widgets
    var text by remember { mutableStateOf<String?>(null) }
    var low by remember { mutableStateOf(adjusted.low) }
    LaunchedEffect(adjusted) { text = engine.readLiveApp(adjusted.file) }
    BackHandler(onBack = onDone)
    val file = text ?: return

    fun change(to: String?) {
        text = to ?: return
        engine.rewriteLiveApp(adjusted.file, to)
    }

    fun set(
        name: String,
        value: String?,
    ) = change(liveAppWith(file, name, value))
    val app = liveAppValue(file, "app")?.let { liveHit(runtime, it) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(onDone) { detectTapGestures { onDone() } }
            .safePadding()
            .padding(PanelGap),
        contentAlignment = if (low) Alignment.TopCenter else Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = ReadingWidth)
                .fillMaxWidth()
                .frame(2.dp, Palette.accent, Palette.background, radius = 20.dp)
                .pointerInput(Unit) { detectTapGestures {} }
                .holdsKeys()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText(app?.label ?: adjusted.file, Modifier.weight(1f), style = Mono.copy(fontSize = TextSize.Item), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BracketAction(stringResource(if (low) R.string.live_adjust_down else R.string.live_adjust_up), Palette.muted) { low = !low }
                BracketAction(stringResource(R.string.live_adjust_done), Palette.accent, onClick = onDone)
            }
            engine.appIn(adjusted.file)?.let { tile ->
                Row(Modifier.offset(x = (-8).dp)) {
                    BracketAction(stringResource(R.string.ask_box_about), Palette.accent) {
                        onDone()
                        state.asking = tile
                    }
                    BracketAction(stringResource(R.string.home_live_whole), Palette.accent) {
                        onDone()
                        state.grow(tile)
                    }
                }
            }
            if (liveAppWith(file, "look", null) == null) {
                BasicText(stringResource(R.string.live_adjust_by_hand), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                return@Column
            }
            val zoom = liveAppValue(file, "zoom")?.toDoubleOrNull() ?: 1.0

            fun zoomed(up: Boolean) = steppedZoom(zoom, up)?.let { { set("zoom", plainNumber(it)) } }
            Stepper(stringResource(R.string.live_adjust_size), zoom, zoomed(up = false), zoomed(up = true))
            for ((side, label) in SIDES) {
                fun trimmed(up: Boolean) = steppedTrim(file, side, up)?.let { { change(it) } }
                Stepper(stringResource(label), liveAppValue(file, side)?.toDoubleOrNull() ?: 0.0, trimmed(up = false), trimmed(up = true))
            }
            FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val look = liveAppValue(file, "look")
                for ((name, label) in LOOKS) Chip(stringResource(label), selected = look == name) { set("look", name?.let { "\"$it\"" }) }
            }
            (app as? AppHit.Android)?.app?.let { StartsOn(it.label, it.component.packageName, liveAppValue(file, "link")) { link -> set("link", link?.let { "\"$it\"" }) } }
        }
    }
}

@Composable
private fun StartsOn(
    label: String,
    pkg: String,
    link: String?,
    onLink: (String?) -> Unit,
) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(stringResource(R.string.live_adjust_starts), style = Mono)
            BasicText(
                link ?: stringResource(R.string.live_adjust_usual),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (link != null) BracketAction(stringResource(R.string.live_adjust_unlink), Palette.muted) { onLink(null) }
        BracketAction(stringResource(R.string.live_adjust_link), Palette.accent) { asking = true }
    }
    if (!asking) return
    val how = stringResource(R.string.live_adjust_link_how)
    val bad = stringResource(R.string.live_adjust_link_bad)
    val cant = stringResource(R.string.live_adjust_link_cant, label)
    var hint by remember { mutableStateOf(how) }
    TextDialog(stringResource(R.string.live_adjust_starts), link.orEmpty(), stringResource(R.string.live_adjust_link_set), hint, onDismiss = { asking = false }) { typed ->
        val address = cleanLink(typed)
        when {
            address == null -> hint = bad
            !opensLink(context, pkg, address) -> hint = cant
            else -> {
                asking = false
                onLink(address)
            }
        }
    }
}

@Composable
private fun Stepper(
    label: String,
    value: Double,
    onLess: (() -> Unit)?,
    onMore: (() -> Unit)?,
) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    BasicText(label, Modifier.weight(1f), style = Mono)
    Row(Modifier.frame(1.dp, Palette.border, radius = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Step("−", stringResource(R.string.live_adjust_less, label), onLess)
        BasicText(stringResource(R.string.live_adjust_percent, (value * 100).roundToInt()), Modifier.widthIn(min = 56.dp), style = Mono.copy(textAlign = TextAlign.Center), softWrap = false)
        Step("+", stringResource(R.string.live_adjust_more, label), onMore)
    }
}

@Composable
private fun Step(
    sign: String,
    label: String,
    run: (() -> Unit)?,
) = BasicText(
    sign,
    Modifier
        .clickable(enabled = run != null) { run?.invoke() }
        .semantics { contentDescription = label }
        .padding(horizontal = 18.dp, vertical = 8.dp),
    style = Mono.copy(color = if (run != null) Palette.foreground else Palette.muted),
)

private val SIDES =
    listOf(
        "trimTop" to R.string.live_adjust_top,
        "trimBottom" to R.string.live_adjust_bottom,
        "trimLeft" to R.string.live_adjust_left,
        "trimRight" to R.string.live_adjust_right,
    )

private val LOOKS =
    listOf(
        null to R.string.live_adjust_own,
        "gray" to R.string.live_adjust_gray,
        "theme" to R.string.live_adjust_theme,
        "inverted" to R.string.live_adjust_inverted,
    )
