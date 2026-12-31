package dev.omalauncher.ui.settings

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import dev.omalauncher.R
import dev.omalauncher.SettingsPage
import dev.omalauncher.theme.Setting
import dev.omalauncher.theme.Style

internal object SettingsIndex {
    private val styled: List<Triple<SettingsPage?, Int, Setting<*>>> =
        with(Style) {
            listOf(
                Triple(SettingsPage.Style, R.string.style_icons, MONOCHROME_ICONS),
                Triple(SettingsPage.Style, R.string.style_icon_pack, ICON_PACK),
                Triple(SettingsPage.Style, R.string.style_launcher_icons, ICON_STYLE),
                Triple(SettingsPage.Style, R.string.style_home_apps, APP_TILES),
                Triple(SettingsPage.Style, R.string.style_app_names, APP_NAMES),
                Triple(SettingsPage.Style, R.string.style_icon_size, ICON_SIZE),
                Triple(SettingsPage.Style, R.string.style_label_size, LABEL_SIZE),
                Triple(SettingsPage.Style, R.string.style_recent_apps, RECENT_APPS),
                Triple(SettingsPage.Style, R.string.style_empty_page_left, EMPTY_PAGE_LEFT),
                Triple(SettingsPage.Style, R.string.style_empty_page_right, EMPTY_PAGE_RIGHT),
                Triple(SettingsPage.Style, R.string.style_parallax, PARALLAX),
                Triple(SettingsPage.Style, R.string.style_page_turn, PAGE_TURN),
                Triple(SettingsPage.Style, R.string.style_app_animation, APP_ANIMATION),
                Triple(SettingsPage.Style, R.string.style_columns, COLUMNS),
                Triple(SettingsPage.Style, R.string.style_corners, CORNER_SCALE),
                Triple(SettingsPage.Style, R.string.style_bar_size, BAR_SIZE),
                Triple(SettingsPage.Style, R.string.style_bar_raise, BAR_RAISE),
                Triple(SettingsPage.Style, R.string.style_strip_size, STRIP_SIZE),
                Triple(SettingsPage.Style, R.string.style_strip_place, STRIP_PLACE),
                Triple(SettingsPage.Style, R.string.style_drawer, DRAWER_COLUMNS),
                Triple(SettingsPage.Style, R.string.style_drawer_sort, DRAWER_SORT),
                Triple(SettingsPage.Style, R.string.style_drawer_density, DRAWER_DENSITY),
                Triple(SettingsPage.Style, R.string.style_gaps_in, GAPS_IN),
                Triple(SettingsPage.Style, R.string.style_gaps_out, GAPS_OUT),
                Triple(SettingsPage.Style, R.string.style_border_width, TILE_BORDER_WIDTH),
                Triple(SettingsPage.Style, R.string.style_opacity, TILE_OPACITY),
                Triple(SettingsPage.Style, R.string.style_frosted_glass, TILE_FROST),
                Triple(SettingsPage.Style, R.string.style_screens_frame, SCREEN_WRAP),
                Triple(SettingsPage.Style, R.string.style_status_bar, STATUS_BAR_SHOWN),
                Triple(SettingsPage.Style, R.string.style_font, FONT),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_up, SWIPE_UP),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_down, SWIPE_DOWN),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_right, SWIPE_RIGHT),
                Triple(SettingsPage.Gestures, R.string.gestures_double_tap, DOUBLE_TAP),
                Triple(SettingsPage.Gestures, R.string.gestures_two_finger_up, TWO_FINGER_UP),
                Triple(SettingsPage.Gestures, R.string.gestures_two_finger_down, TWO_FINGER_DOWN),
                Triple(SettingsPage.Gestures, R.string.gestures_pinch, PINCH),
                Triple(SettingsPage.Gestures, R.string.gestures_sensitivity, GESTURE_SENSITIVITY),
                Triple(SettingsPage.Gestures, R.string.gestures_edge_strip, EDGE_STRIP),
                Triple(SettingsPage.Gestures, R.string.gestures_haptics, HAPTICS),
                Triple(SettingsPage.Gestures, R.string.gestures_pen_tap, PEN_TAP),
                Triple(SettingsPage.Gestures, R.string.gestures_pen_click, PEN_CLICK),
                Triple(SettingsPage.Performance, R.string.performance_frame_rate, FRAME_RATE),
                Triple(SettingsPage.Performance, R.string.performance_animations, ANIMATION_SPEED),
                Triple(SettingsPage.Performance, R.string.performance_blur_strength, FROST_STRENGTH),
                Triple(SettingsPage.Performance, R.string.performance_boxes_live, BOXES_LIVE),
                Triple(SettingsPage.Performance, R.string.performance_box_rate, BOX_RATE),
                Triple(SettingsPage.Performance, R.string.performance_on_battery, ON_BATTERY),
                Triple(SettingsPage.LiveApps, R.string.live_apps_trim_top, BOX_TRIM_TOP),
                Triple(SettingsPage.LiveApps, R.string.live_apps_trim_bottom, BOX_TRIM_BOTTOM),
                Triple(SettingsPage.LiveApps, R.string.live_apps_tint, BOX_TINT),
                Triple(SettingsPage.LiveApps, R.string.live_apps_idle_title, BOX_IDLE),
                Triple(SettingsPage.Routines, R.string.routines_cues, ROUTINE_CUES),
                Triple(SettingsPage.Routines, R.string.routines_agents_phone, AGENTS_PHONE),
                Triple(SettingsPage.Routines, R.string.routines_agents_texts, AGENTS_TEXTS),
                Triple(SettingsPage.Routines, R.string.routines_agents_background, AGENTS_BACKGROUND),
                Triple(SettingsPage.Routines, R.string.routines_live, LIVE_UPDATES),
                Triple(SettingsPage.Routines, R.string.routines_link_phone, LINK_PHONE),
            )
        }

    private val rows: List<Triple<SettingsPage?, Int, String>> =
        listOf(
            Triple(SettingsPage.Performance, R.string.performance_title, "speed fast slow battery preset hz smooth"),
            Triple(SettingsPage.Performance, R.string.performance_preset, "battery balanced max"),
            Triple(SettingsPage.Performance, R.string.performance_check_title, "speed test benchmark measure"),
            Triple(SettingsPage.LiveApps, R.string.live_apps_title, "app in a box, wireless debugging, usb debugging, keep connected"),
            Triple(SettingsPage.Style, R.string.settings_style, "theme wallpaper colors icons font background"),
            Triple(SettingsPage.Pages, R.string.settings_pages, "home pages order widgets"),
            Triple(SettingsPage.Gestures, R.string.settings_gestures, "swipe tap pinch discover drawer"),
            Triple(SettingsPage.Routines, R.string.routines_title, "schedule time place charging tiles quick settings prompts now bar notification saved tasks"),
            Triple(SettingsPage.Linux, R.string.settings_linux, "terminal arch gpu cpu storage remove"),
            Triple(SettingsPage.Linux, R.string.child_limit_title, "phantom process killer 32 killed developer options"),
            Triple(SettingsPage.Agents, R.string.settings_agents, "claude codex antigravity cursor grok gemini default"),
            Triple(SettingsPage.Packages, R.string.settings_packages, "install pacman software"),
            Triple(SettingsPage.Computers, R.string.link_computers_title, "pc mac link clipboard wi-fi"),
            Triple(SettingsPage.Permissions, R.string.settings_permissions, "allow access notifications calendar microphone location battery"),
            Triple(SettingsPage.Backup, R.string.backup_title, "restore export import save"),
            Triple(SettingsPage.Store, R.string.home_browse_store, "widgets faces panels themes download"),
            Triple(SettingsPage.Licenses, R.string.settings_licenses, "open source"),
            Triple(null, R.string.voice_section_skydive, "gemini live key screen voice background tasks you showed limit cost"),
            Triple(null, R.string.voice_section_speech, "voice language speed reading recognition parakeet supertonic"),
            Triple(null, R.string.voice_section_conversation, "talk listen again barge in"),
            Triple(null, R.string.voice_section_orb, "bubble screen access agent notes undo shake"),
            Triple(null, R.string.voice_section_video, "camera watch"),
            Triple(null, R.string.voice_section_messages, "earbuds headphones read aloud"),
            Triple(null, R.string.voice_low_energy, "battery stop listening wake word"),
        )

    @WorkerThread
    fun all(resources: Resources): List<SettingsHit> =
        rows.map { (page, title, about) -> SettingsHit(page, resources.getString(title), about) } +
            styled.map { (page, title, setting) -> SettingsHit(page, resources.getString(title), setting.doc.substringBefore(". ").substringBefore(": \"")) }

    @StringRes
    fun nameOf(page: SettingsPage?): Int =
        when (page) {
            null -> R.string.settings_search_voice
            SettingsPage.Style -> R.string.settings_style
            SettingsPage.Pages -> R.string.settings_pages
            SettingsPage.Gestures -> R.string.settings_gestures
            SettingsPage.Routines -> R.string.routines_title
            SettingsPage.Linux -> R.string.settings_linux
            SettingsPage.Agents -> R.string.settings_agents
            SettingsPage.Packages -> R.string.settings_packages
            SettingsPage.Computers -> R.string.link_computers_title
            SettingsPage.Permissions -> R.string.settings_permissions
            SettingsPage.Backup -> R.string.backup_title
            SettingsPage.Licenses -> R.string.settings_licenses
            SettingsPage.Performance -> R.string.performance_title
            SettingsPage.LiveApps -> R.string.live_apps_title
            else -> R.string.home_browse_store
        }
}
