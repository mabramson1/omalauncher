package dev.omalauncher.ui.voice

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.skydive.Route
import dev.omalauncher.skydive.Routes
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SkydiveRoutes(
    routes: Routes,
    onWatch: () -> Unit,
    onDo: (Route) -> Unit,
    onButton: (Route) -> Unit,
) {
    BracketAction(stringResource(R.string.skydive_watch), Palette.accent, Modifier.padding(top = 8.dp).offset(x = (-8).dp), onClick = onWatch)
    BasicText(stringResource(R.string.skydive_watch_hint), Modifier.padding(bottom = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
    val all = remember(routes.changes) { routes.all().asReversed() }
    var shown by remember { mutableStateOf(false) }
    if (all.isEmpty()) return BasicText(stringResource(R.string.skydive_routes_none), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
    Column {
        BasicText(stringResource(R.string.skydive_routes, all.size), style = Mono.copy(color = Palette.green, fontSize = TextSize.Small))
        Row(Modifier.offset(x = (-8).dp)) {
            BracketAction(stringResource(if (shown) R.string.skydive_routes_hide else R.string.skydive_routes_show), Palette.accent) { shown = !shown }
            BracketAction(stringResource(R.string.skydive_routes_forget_all), Palette.muted) { routes.clear() }
        }
        if (!shown) return@Column
        for (route in all) {
            BasicText(route.example, Modifier.padding(top = 8.dp), style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Small))
            if (route.taught) BasicText(stringResource(R.string.skydive_shown_mark), style = Mono.copy(color = Palette.green, fontSize = TextSize.Small))
            BasicText(route.shown, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            FlowRow(Modifier.offset(x = (-8).dp)) {
                if (route.runsAlone) {
                    BracketAction(stringResource(R.string.skydive_shown_do), Palette.accent) { onDo(route) }
                    BracketAction(stringResource(R.string.task_button_add), Palette.accent) { onButton(route) }
                }
                BracketAction(stringResource(R.string.skydive_routes_forget), Palette.muted) { routes.forget(route) }
            }
        }
    }
}
