package dev.omalauncher.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.home.LiveAppsSetting

@Composable
internal fun LiveAppsScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
    onPerformance: () -> Unit,
) {
    val style = runtime.style
    OverlayPanel(stringResource(R.string.live_apps_title), onDismiss, actions = { PageReset(style, PageSettings.liveApps) }, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(LocalPanelScrollEnd.current).padding(horizontal = 4.dp)) {
            LiveAppsSetting(runtime)

            Heading(R.string.live_apps_new)
            NumberSlider(R.string.live_apps_trim_top, style, Style.BOX_TRIM_TOP, remember { mutableStateOf(null) })
            NumberSlider(R.string.live_apps_trim_bottom, style, Style.BOX_TRIM_BOTTOM, remember { mutableStateOf(null) })
            About(R.string.live_apps_trim_hint)

            Heading(R.string.live_apps_look)
            NumberSlider(R.string.live_apps_tint, style, Style.BOX_TINT, remember { mutableStateOf(null) })
            About(R.string.live_apps_tint_hint)

            Heading(R.string.live_apps_idle_title)
            ChoiceOption(R.string.live_apps_idle, listOf(R.string.live_apps_idle_run to "run", R.string.live_apps_idle_freeze to "freeze"), Style.BOX_IDLE, style)
            if (style.style[Style.BOX_IDLE] == "freeze") {
                CountOption(R.string.live_apps_idle_after, Style.BOX_IDLE_AFTER, style, listOf(1, 2, 5, 10, 30, 60)) { stringResource(R.string.live_apps_minutes, it) }
            }
            About(R.string.live_apps_idle_hint)

            BracketAction(stringResource(R.string.live_apps_more), Palette.accent, Modifier.padding(top = 8.dp).offset(x = (-8).dp), onClick = onPerformance)
        }
    }
}
