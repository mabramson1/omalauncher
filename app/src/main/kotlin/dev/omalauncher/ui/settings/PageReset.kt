package dev.omalauncher.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.omalauncher.R
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Setting
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.ConfirmDialog

internal object PageSettings {
    private val CONTENT = with(Style) { listOf(THEME, BACKGROUND, WALLPAPER, LOCK_WALLPAPER, ICON_PACK) }

    val performance: List<Setting<*>> = with(Style) { listOf(FRAME_RATE, ANIMATION_SPEED, TILE_FROST, FROST_STRENGTH, BOX_RATE, BOXES_LIVE, ON_BATTERY, AUTO_PRESET, AUTO_CHARGING, AUTO_BELOW, COMPILE_UPDATES) }

    val liveApps: List<Setting<*>> = with(Style) { listOf(BOX_TRIM_TOP, BOX_TRIM_BOTTOM, BOX_TINT, BOX_IDLE, BOX_IDLE_AFTER) }

    val pages: List<Setting<*>> = listOf(Style.HOME_PAGE)

    val routines: List<Setting<*>> =
        with(Style) { listOf(ROUTINE_CUES, SCRUB_PHI, AGENTS_PHONE, AGENTS_TEXTS, AGENTS_MCP, AGENTS_BACKGROUND, LIVE_UPDATES, LIVE_TIMER, LIVE_STEPS, LIVE_SAMSUNG, LINK_PHONE) }

    val gestures: List<Setting<*>> =
        with(Style) {
            listOf(SWIPE_UP, SWIPE_DOWN, SWIPE_DOWN_LEFT, SWIPE_DOWN_RIGHT, SWIPE_RIGHT, DOUBLE_TAP, TWO_FINGER_UP, TWO_FINGER_DOWN, PINCH, GESTURE_SENSITIVITY, EDGE_STRIP, HAPTICS, PEN_TAP, PEN_CLICK, PEN_DOUBLE_CLICK, APP_SWIPE_UP)
        }

    val style: List<Setting<*>> =
        with(Style) {
            listOf(MONOCHROME_ICONS, ICON_STYLE, APP_TILES, APP_NAMES, ICON_SIZE, LABEL_SIZE, BAR_SIZE, BAR_RAISE, STRIP_SIZE, STRIP_PLACE, RECENT_APPS, EMPTY_PAGE_LEFT, EMPTY_PAGE_RIGHT, PARALLAX, PAGE_TURN, APP_ANIMATION, COLUMNS) +
                listOf(FORCE_SINGLE_PAGE, COVER_SCREEN, UNFOLDED_LAYOUT, UNFOLDED_COLUMNS, CORNER_SCALE, GAPS_IN, GAPS_OUT, TILE_BORDER_WIDTH, TILE_OPACITY, TILE_FROST, FROST_STRENGTH, DRAWER_COLUMNS, DRAWER_SORT, DRAWER_DENSITY) +
                listOf(SCREEN_WRAP, SCREEN_GAPS_OUT, SCREEN_BORDER_WIDTH, KEYBAR_GAPS_OUT, KEYBAR_BORDER_WIDTH, STATUS_BAR_SHOWN) + STATUS_BAR.all + NAVIGATION_BAR.all + listOf(FONT, TERMINAL_BUILT_IN, TERMINAL_FONT, TERMINAL_TEXT, TERMINAL_SUGGESTIONS, TERMINAL_SPLASH, KEYBOARD_BUTTON)
        } - CONTENT.toSet()
}

@Composable
internal fun PageReset(
    changed: Boolean,
    @StringRes message: Int = R.string.page_reset_message,
    onReset: () -> Unit,
) {
    if (!changed) return
    var asking by remember { mutableStateOf(false) }
    BracketAction(stringResource(R.string.page_reset), Palette.muted) { asking = true }
    if (!asking) return
    ConfirmDialog(stringResource(R.string.page_reset_title), stringResource(message), stringResource(R.string.page_reset_confirm), onDismiss = { asking = false }) {
        asking = false
        onReset()
    }
}

@Composable
internal fun PageReset(
    style: StyleStore,
    settings: List<Setting<*>>,
    @StringRes message: Int = R.string.page_reset_message,
) = PageReset(style.style.differs(settings), message) { style.update { it.reset(settings) } }
