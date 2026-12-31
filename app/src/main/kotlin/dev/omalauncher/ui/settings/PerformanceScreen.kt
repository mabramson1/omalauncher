package dev.omalauncher.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Preset
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import kotlin.math.roundToInt

@Composable
internal fun PerformanceScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val style = runtime.style
    OverlayPanel(stringResource(R.string.performance_title), onDismiss, actions = { PageReset(style, PageSettings.performance) }, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(LocalPanelScrollEnd.current).padding(horizontal = 4.dp)) {
            val preset = Preset.of(style.style)
            Heading(R.string.performance_preset)
            Segments(Preset.entries.map { stringResource(it.label) }, preset?.ordinal ?: -1) { i -> style.update { Preset.entries[i].on(it) } }
            About(preset?.about ?: R.string.performance_custom)

            Heading(R.string.performance_drawing)
            ChoiceOption(
                R.string.performance_frame_rate,
                listOf(R.string.performance_frame_auto to "auto", R.string.performance_frame_max to "max", R.string.performance_frame_60 to "60"),
                Style.FRAME_RATE,
                style,
            )
            val display = LocalView.current.display
            val highest = remember(display) { display?.supportedModes?.maxOfOrNull { it.refreshRate }?.roundToInt() }
            if (highest != null) About(stringResource(R.string.performance_frame_hint, highest))
            ChoiceOption(
                R.string.performance_animations,
                listOf(R.string.performance_animations_off to "off", R.string.performance_animations_fast to "fast", R.string.performance_animations_normal to "normal", R.string.performance_animations_slow to "slow"),
                Style.ANIMATION_SPEED,
                style,
            )
            Flag(R.string.performance_blur, R.string.style_on, R.string.style_off, style, Style.TILE_FROST)
            if (style.style[Style.TILE_FROST]) NumberSlider(R.string.performance_blur_strength, style, Style.FROST_STRENGTH, remember { mutableStateOf(null) })

            Heading(R.string.performance_boxes)
            ChoiceOption(R.string.performance_box_rate, listOf(R.string.performance_box_screen to "screen") + BOX_RATES, Style.BOX_RATE, style)
            About(R.string.performance_box_rate_hint)
            CountOption(R.string.performance_boxes_live, Style.BOXES_LIVE, style) { if (it == 0) stringResource(R.string.performance_boxes_all) else "$it" }
            About(R.string.performance_boxes_live_hint)

            Heading(R.string.performance_on_battery_title)
            ChoiceOption(R.string.performance_on_battery, listOf(R.string.performance_on_battery_full to "full", R.string.performance_on_battery_less to "less"), Style.ON_BATTERY, style)
            About(R.string.performance_on_battery_hint)
        }
    }
}

@Composable
internal fun About(
    @StringRes text: Int,
) = About(stringResource(text))

@Composable
internal fun About(text: String) = BasicText(text, Modifier.padding(top = 2.dp, bottom = 6.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))

internal val Preset.label
    @StringRes get() =
        when (this) {
            Preset.Battery -> R.string.performance_battery
            Preset.Balanced -> R.string.performance_balanced
            Preset.Max -> R.string.performance_max
        }

private val Preset.about
    @StringRes get() =
        when (this) {
            Preset.Battery -> R.string.performance_preset_battery_how
            Preset.Balanced -> R.string.performance_preset_balanced_how
            Preset.Max -> R.string.performance_preset_max_how
        }

private val BOX_RATES = listOf(R.string.performance_rate_60 to "60", R.string.performance_rate_30 to "30", R.string.performance_rate_15 to "15")
