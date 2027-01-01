package dev.omalauncher.ui.settings

import dev.omalauncher.ui.LocalPanelScrollEnd
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.theme.OmarchyTheme
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import kotlinx.coroutines.launch
import dev.omalauncher.ui.ConfirmDialog
import dev.omalauncher.theme.Corners
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.SeekLanding
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextDialog
import dev.omalauncher.ui.TextSize

@Composable
fun StyleScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
    onBrowse: () -> Unit,
    onWallpapers: () -> Unit,
    onAgent: (title: String, command: (bin: String) -> String) -> Unit,
) {
    val store = runtime.themes
    val scope = rememberCoroutineScope()
    RescanThemes(store)
    var installOpen by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<OmarchyTheme?>(null) }
    val linux by runtime.bootstrap.state.collectAsState()
    val style = runtime.style
    OverlayPanel(stringResource(R.string.style_title), onDismiss, actions = { PageReset(style, PageSettings.style, R.string.page_reset_style) }, scrollsUnderBars = true) {
        val draggedOpacity = remember { mutableStateOf<Double?>(null) }
        val list = rememberLazyListState()
        SeekLanding(list)
        LazyColumn(state = list, contentPadding = LocalPanelScrollEnd.current) {
            item {
                ThemeSection(
                    store,
                    onBrowse = onBrowse,
                    onInstall = {
                        store.clearInstallError()
                        installOpen = true
                    },
                    onRemove = { removing = it },
                )
            }
            store.current?.let { theme -> item { WallpaperSection(runtime, theme, onAgent, onStore = onWallpapers) } }
            item { Heading(R.string.style_home_screen) }
            item { Flag(R.string.style_icons, R.string.style_monochrome, R.string.style_colored, style, Style.MONOCHROME_ICONS) }
            item { IconPackOption(style) }
            item { ChoiceOption(R.string.style_launcher_icons, listOf(R.string.style_icons_smooth to Style.SMOOTH_ICONS, R.string.style_icons_pixel to Style.PIXEL_ICONS), Style.ICON_STYLE, style) }
            item { Flag(R.string.style_home_apps, R.string.style_boxed, R.string.style_icon_only, style, Style.APP_TILES) }
            item { Flag(R.string.style_app_names, R.string.style_shown, R.string.style_hidden, style, Style.APP_NAMES) }
            item { NumberSlider(R.string.style_icon_size, style, Style.ICON_SIZE, remember { mutableStateOf(null) }) }
            if (style.style[Style.APP_NAMES]) item { NumberSlider(R.string.style_label_size, style, Style.LABEL_SIZE, remember { mutableStateOf(null) }) }
            item { Flag(R.string.style_recent_apps, R.string.style_shown, R.string.style_hidden, style, Style.RECENT_APPS) }
            if (style.style[Style.RECENT_APPS]) item { BarFileOption(runtime, onAgent, STRIP_TEXTS) }
            item { HomePageOption(runtime.widgets, style) }
            item { Flag(R.string.style_empty_page_left, R.string.style_shown, R.string.style_hidden, style, Style.EMPTY_PAGE_LEFT) }
            item { Flag(R.string.style_empty_page_right, R.string.style_shown, R.string.style_hidden, style, Style.EMPTY_PAGE_RIGHT) }
            item { Flag(R.string.style_parallax, R.string.style_on, R.string.style_off, style, Style.PARALLAX) }
            item { ChoiceOption(R.string.style_page_turn, listOf(R.string.style_page_turn_flat to "flat", R.string.style_page_turn_curl to "curl"), Style.PAGE_TURN, style) }
            item { Flag(R.string.style_app_animation, R.string.style_on, R.string.style_off, style, Style.APP_ANIMATION) }
            item { CountOption(R.string.style_columns, Style.COLUMNS, style) }
            item { Flag(R.string.style_pages, R.string.style_pages_one, R.string.style_pages_auto, style, Style.FORCE_SINGLE_PAGE) }
            item { Flag(R.string.style_cover_screen, R.string.style_cover_upright, R.string.style_cover_turned, style, Style.COVER_SCREEN) }
            item { Flag(R.string.style_unfolded, R.string.style_unfolded_own, R.string.style_unfolded_pages, style, Style.UNFOLDED_LAYOUT) }
            if (style.style[Style.UNFOLDED_LAYOUT]) item { CountOption(R.string.style_unfolded_columns, Style.UNFOLDED_COLUMNS, style) }
            item { NumberOption(R.string.style_corners, Corners.entries.map { it.label to it.scale.toDouble() }, Style.CORNER_SCALE, style) }
            item { NumberSlider(R.string.style_corners_exact, style, Style.CORNER_SCALE, remember { mutableStateOf(null) }) }

            item { Heading(R.string.style_bar_heading) }
            item { NumberSlider(R.string.style_bar_size, style, Style.BAR_SIZE, remember { mutableStateOf(null) }) }
            item { NumberSlider(R.string.style_bar_raise, style, Style.BAR_RAISE, remember { mutableStateOf(null) }) }
            if (style.style[Style.RECENT_APPS]) {
                item { NumberSlider(R.string.style_strip_size, style, Style.STRIP_SIZE, remember { mutableStateOf(null) }) }
                item { ChoiceOption(R.string.style_strip_place, listOf(R.string.style_strip_above to "above", R.string.style_strip_below to "below"), Style.STRIP_PLACE, style) }
            }

            item { Heading(R.string.style_drawer) }
            item { CountOption(R.string.style_drawer_columns, Style.DRAWER_COLUMNS, style, listOf(0, 3, 4, 5, 6, 7, 8)) { if (it == 0) stringResource(R.string.style_drawer_columns_auto) else "$it" } }
            item { ChoiceOption(R.string.style_drawer_sort, listOf(R.string.style_drawer_name to "name", R.string.style_drawer_used to "used", R.string.style_drawer_new to "new"), Style.DRAWER_SORT, style) }
            item { ChoiceOption(R.string.style_drawer_density, listOf(R.string.style_drawer_compact to "compact", R.string.style_drawer_normal to "normal", R.string.style_drawer_roomy to "roomy"), Style.DRAWER_DENSITY, style) }
            item { About(R.string.style_drawer_own) }
            item { HomePreview(runtime, draggedOpacity.value) }
            // Like Hyprland's gaps_in, gaps_out and border_size; the colors are in style.toml.
            item { Heading(R.string.style_widgets) }
            item { Stepper(R.string.style_gaps_in, style, Style.GAPS_IN) }
            item { Stepper(R.string.style_gaps_out, style, Style.GAPS_OUT) }
            item { Stepper(R.string.style_border_width, style, Style.TILE_BORDER_WIDTH) }
            item { NumberSlider(R.string.style_opacity, style, Style.TILE_OPACITY, draggedOpacity) }
            item { Flag(R.string.style_frosted_glass, R.string.style_on, R.string.style_off, style, Style.TILE_FROST) }
            if (style.style[Style.TILE_FROST]) item { NumberSlider(R.string.style_blur_strength, style, Style.FROST_STRENGTH, remember { mutableStateOf(null) }) }
            item { WidgetPreview(draggedOpacity.value) }
            item { Heading(R.string.style_screens) }
            item { Flag(R.string.style_screens_frame, R.string.style_screens_wrap, R.string.style_screens_inset, style, Style.SCREEN_WRAP) }
            if (!style.style[Style.SCREEN_WRAP]) item { Stepper(R.string.style_gaps_out, style, Style.SCREEN_GAPS_OUT) }
            item { Stepper(R.string.style_border_width, style, Style.SCREEN_BORDER_WIDTH) }
            // keybar.owl reads these as gapsOut and borderWidth.
            item { Heading(R.string.style_keybar) }
            item { BarFileOption(runtime, onAgent, KEYBAR_TEXTS) }
            item { Stepper(R.string.style_gaps_out, style, Style.KEYBAR_GAPS_OUT) }
            item { Stepper(R.string.style_border_width, style, Style.KEYBAR_BORDER_WIDTH) }
            item { Heading(R.string.style_system_bars) }
            item { Flag(R.string.style_status_bar, R.string.style_shown, R.string.style_hidden, style, Style.STATUS_BAR_SHOWN) }
            item { Flag(R.string.style_bars_background, R.string.style_shown, R.string.style_hidden, style, Style.STATUS_BAR.framed, Style.NAVIGATION_BAR.framed) }
            item { Stepper(R.string.style_border_width, style, Style.STATUS_BAR.borderWidth, Style.NAVIGATION_BAR.borderWidth) }
            if (linux == LinuxState.Installed) {
                item { Heading(R.string.style_launcher_widgets) }
                item {
                    val fonts = listOf(Style.SYSTEM_FONT) + runtime.terminalFont.families
                    val systemFont = stringResource(R.string.style_system_font)
                    FontOption(fonts, style.style[Style.FONT], label = { if (it == Style.SYSTEM_FONT) systemFont else it }) { family ->
                        style.update { it.with(Style.FONT, family) }
                    }
                }
                item { TerminalSection(runtime.terminalFont, runtime.launcherFont, style, runtime.agents.default?.name) }
                item {
                    BasicText(
                        stringResource(R.string.style_more_settings, "~/${StyleStore.GUEST_DIR}/defaults.toml"),
                        Modifier.padding(top = 20.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                }
            }
        }
        if (installOpen) {
            TextDialog(
                stringResource(R.string.style_install_theme),
                "",
                stringResource(R.string.style_install),
                hint = stringResource(R.string.style_install_hint),
                onDismiss = { installOpen = false },
            ) { url ->
                installOpen = false
                scope.launch { store.install(url) }
            }
        }
        removing?.let { theme ->
            val builtIn = theme.dirs.size > 1
            ConfirmDialog(
                stringResource(R.string.style_remove_theme_title, theme.title.lowercase()),
                stringResource(if (builtIn) R.string.style_remove_theme_builtin else R.string.style_remove_deleted),
                stringResource(R.string.style_remove),
                onDismiss = { removing = null },
            ) {
                removing = null
                scope.launch { store.remove(theme) }
            }
        }
    }
}
