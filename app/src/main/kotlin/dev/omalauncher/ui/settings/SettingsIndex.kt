package dev.omalauncher.ui.settings

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import dev.omalauncher.R
import dev.omalauncher.SettingsPage
import dev.omalauncher.theme.Setting
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.voice.CONVERSATION_SWITCHES
import dev.omalauncher.ui.voice.ORB_SWITCHES
import dev.omalauncher.ui.voice.SCREEN_EXTRAS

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
                Triple(SettingsPage.Style, R.string.style_drawer_columns, DRAWER_COLUMNS),
                Triple(SettingsPage.Style, R.string.style_drawer_sort, DRAWER_SORT),
                Triple(SettingsPage.Style, R.string.style_drawer_density, DRAWER_DENSITY),
                Triple(SettingsPage.Style, R.string.style_gaps_in, GAPS_IN),
                Triple(SettingsPage.Style, R.string.style_gaps_out, GAPS_OUT),
                Triple(SettingsPage.Style, R.string.style_border_width, TILE_BORDER_WIDTH),
                Triple(SettingsPage.Style, R.string.style_opacity, TILE_OPACITY),
                Triple(SettingsPage.Style, R.string.style_frosted_glass, TILE_FROST),
                Triple(SettingsPage.Style, R.string.style_corners_exact, CORNER_SCALE),
                Triple(SettingsPage.Style, R.string.style_home_page, HOME_PAGE),
                Triple(SettingsPage.Style, R.string.style_screens_frame, SCREEN_WRAP),
                Triple(SettingsPage.Style, R.string.style_status_bar, STATUS_BAR_SHOWN),
                Triple(SettingsPage.Style, R.string.style_font, FONT),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_up, SWIPE_UP),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_down, SWIPE_DOWN),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_down_left, SWIPE_DOWN_LEFT),
                Triple(SettingsPage.Gestures, R.string.gestures_swipe_down_right, SWIPE_DOWN_RIGHT),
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
                Triple(SettingsPage.Gestures, R.string.gestures_pen_double_click, PEN_DOUBLE_CLICK),
                Triple(SettingsPage.Performance, R.string.performance_frame_rate, FRAME_RATE),
                Triple(SettingsPage.Performance, R.string.performance_animations, ANIMATION_SPEED),
                Triple(SettingsPage.Performance, R.string.performance_blur_strength, FROST_STRENGTH),
                Triple(SettingsPage.Performance, R.string.performance_boxes_live, BOXES_LIVE),
                Triple(SettingsPage.Performance, R.string.performance_box_rate, BOX_RATE),
                Triple(SettingsPage.Performance, R.string.performance_on_battery_title, ON_BATTERY),
                Triple(SettingsPage.Performance, R.string.performance_auto, AUTO_PRESET),
                Triple(SettingsPage.Performance, R.string.performance_auto_charging, AUTO_CHARGING),
                Triple(SettingsPage.Performance, R.string.performance_auto_below, AUTO_BELOW),
                Triple(SettingsPage.Performance, R.string.performance_compile_updates, COMPILE_UPDATES),
                Triple(SettingsPage.LiveApps, R.string.live_apps_trim_top, BOX_TRIM_TOP),
                Triple(SettingsPage.LiveApps, R.string.live_apps_trim_bottom, BOX_TRIM_BOTTOM),
                Triple(SettingsPage.LiveApps, R.string.live_apps_tint, BOX_TINT),
                Triple(SettingsPage.LiveApps, R.string.live_apps_idle_title, BOX_IDLE),
                Triple(SettingsPage.Routines, R.string.routines_cues, ROUTINE_CUES),
                Triple(SettingsPage.Routines, R.string.routines_agents_phone, AGENTS_PHONE),
                Triple(SettingsPage.Routines, R.string.routines_agents_texts, AGENTS_TEXTS),
                Triple(SettingsPage.Routines, R.string.routines_agents_mcp, AGENTS_MCP),
                Triple(SettingsPage.Routines, R.string.routines_agents_background, AGENTS_BACKGROUND),
                Triple(SettingsPage.Routines, R.string.routines_scrub, SCRUB_PHI),
                Triple(SettingsPage.Routines, R.string.routines_live, LIVE_UPDATES),
                Triple(SettingsPage.Routines, R.string.routines_link_phone, LINK_PHONE),
            )
        }

    private val pages: List<Triple<SettingsPage, Int, String>> =
        listOf(
            Triple(SettingsPage.Performance, R.string.performance_title, "speed fast slow battery preset hz smooth"),
            Triple(SettingsPage.LiveApps, R.string.live_apps_title, "app in a box, wireless debugging, usb debugging, keep connected"),
            Triple(SettingsPage.Style, R.string.settings_style, "theme wallpaper colors icons font background"),
            Triple(SettingsPage.Pages, R.string.settings_pages, "home pages order widgets"),
            Triple(SettingsPage.Gestures, R.string.settings_gestures, "swipe tap pinch discover drawer"),
            Triple(SettingsPage.Routines, R.string.routines_title, "schedule time place charging tiles quick settings prompts now bar notification saved tasks"),
            Triple(SettingsPage.Linux, R.string.settings_linux, "terminal arch gpu cpu storage remove"),
            Triple(SettingsPage.Agents, R.string.settings_agents, "claude codex antigravity cursor grok gemini default"),
            Triple(SettingsPage.Packages, R.string.settings_packages, "install pacman software"),
            Triple(SettingsPage.Computers, R.string.link_computers_title, "pc mac link clipboard wi-fi"),
            Triple(SettingsPage.Permissions, R.string.settings_permissions, "allow access notifications calendar microphone location battery"),
            Triple(SettingsPage.Backup, R.string.backup_title, "restore export import save"),
            Triple(SettingsPage.Store, R.string.home_browse_store, "widgets faces panels themes download"),
            Triple(SettingsPage.Licenses, R.string.settings_licenses, "open source"),
        )

    private val rows: List<Triple<SettingsPage, Int, String>> =
        listOf(
            Triple(SettingsPage.Settings, R.string.settings_language, "app language english translation"),
            Triple(SettingsPage.Performance, R.string.performance_preset, "battery balanced max"),
            Triple(SettingsPage.Performance, R.string.performance_compile_title, "compile stutter slow after update dexopt"),
            Triple(SettingsPage.Performance, R.string.performance_check_title, "speed test benchmark measure"),
            Triple(SettingsPage.Linux, R.string.child_limit_title, "phantom process killer 32 killed developer options"),
            Triple(SettingsPage.Routines, R.string.routines_schedule, "rule time day place charging bluetooth"),
            Triple(SettingsPage.Routines, R.string.routines_prompts, "pinned questions above the bar"),
            Triple(SettingsPage.Routines, R.string.routines_tiles, "android quick settings panel buttons"),
        )

    private val sections: List<Pair<Int, String>> =
        listOf(
            R.string.voice_section_skydive to "gemini live key screen voice background tasks you showed limit cost",
            R.string.voice_section_speech to "voice language speed reading recognition parakeet supertonic",
            R.string.voice_section_conversation to "talk listen again barge in",
            R.string.voice_section_orb to "bubble screen access agent notes undo shake",
            R.string.voice_section_video to "camera watch",
            R.string.voice_section_messages to "earbuds headphones read aloud",
        )

    private class Spoken(
        val within: Int?,
        val title: Int,
        val about: String = "",
        val hint: Int? = null,
    )

    private val spoken: List<Spoken> =
        listOf(
            Spoken(null, R.string.voice_low_energy, "battery stop listening wake word", R.string.voice_low_energy_hint),
            Spoken(R.string.voice_section_skydive, R.string.skydive_setting, hint = R.string.skydive_setting_hint),
            Spoken(R.string.voice_section_skydive, R.string.background_row, "hidden second screen wireless debugging"),
            Spoken(R.string.voice_section_skydive, R.string.skydive_limit, "gemini cost money dollars month"),
            Spoken(R.string.voice_section_skydive, R.string.skydive_looks, "calendar notifications texts sms messages questions look up"),
            Spoken(R.string.voice_section_skydive, R.string.skydive_voice, "gemini voice"),
            Spoken(R.string.voice_section_skydive, R.string.skydive_answers, "auto oma typed tasks who answers"),
            Spoken(R.string.voice_section_skydive, R.string.skydive_any_app, hint = R.string.skydive_any_app_hint),
            Spoken(R.string.voice_section_speech, R.string.voice_language),
            Spoken(R.string.voice_section_speech, R.string.voice_recognition, "parakeet on device speech to text"),
            Spoken(R.string.voice_section_speech, R.string.voice_microphone, "mic headphones headset bluetooth buds", R.string.voice_microphone_hint),
            Spoken(R.string.voice_section_speech, R.string.voice_send_after, "pause silence"),
            Spoken(R.string.voice_section_speech, R.string.voice_reading, "supertonic on device voice"),
            Spoken(R.string.voice_section_speech, R.string.voice_gemini_reads, hint = R.string.voice_gemini_reads_hint),
            Spoken(R.string.voice_section_speech, R.string.voice_speed, "faster slower talking rate"),
            Spoken(R.string.voice_section_typing, R.string.voice_typing_mic, "dictation dictate type keyboard", R.string.voice_typing_mic_hint),
            Spoken(R.string.voice_section_typing, R.string.voice_keyboard_setting, "dictation dictate type input method", R.string.voice_keyboard_hint),
            Spoken(R.string.voice_section_conversation, R.string.voice_fast, hint = R.string.voice_fast_hint),
            Spoken(R.string.voice_section_orb, R.string.voice_home_bubble, "floating button"),
            Spoken(R.string.voice_section_orb, R.string.voice_screen, "accessibility"),
            Spoken(R.string.voice_section_orb, R.string.voice_talk_here, hint = R.string.voice_talk_here_hint),
            Spoken(R.string.voice_section_orb, R.string.voice_orb_flash),
            Spoken(R.string.voice_section_orb, R.string.voice_orb_awake),
            Spoken(R.string.voice_section_orb, R.string.voice_orb_wait),
            Spoken(R.string.voice_section_orb, R.string.voice_orb_notes),
            Spoken(R.string.voice_section_orb, R.string.voice_orb_shake),
            Spoken(R.string.voice_section_orb, R.string.voice_orb_keep_going, hint = R.string.voice_orb_keep_going_hint),
            Spoken(R.string.voice_section_video, R.string.voice_video, hint = R.string.voice_video_hint),
            Spoken(R.string.voice_section_video, R.string.voice_watch, hint = R.string.voice_watch_hint),
            Spoken(R.string.voice_section_messages, R.string.voice_messages, hint = R.string.voice_messages_hint),
            Spoken(R.string.voice_section_messages, R.string.voice_messages_from, hint = R.string.voice_messages_from_hint),
            Spoken(R.string.voice_section_more, R.string.voice_share, hint = R.string.voice_share_hint),
            Spoken(R.string.voice_section_more, R.string.voice_wake_word, "hi oma hey listen always"),
        ) + CONVERSATION_SWITCHES.map { (_, title, hint) -> Spoken(R.string.voice_section_conversation, title, hint = hint) } +
            ORB_SWITCHES.map { (_, title) -> Spoken(R.string.voice_section_orb, title) } +
            SCREEN_EXTRAS.map { (_, title, hint) -> Spoken(R.string.voice_section_orb, title, hint = hint) }

    @WorkerThread
    fun all(resources: Resources): List<SettingsHit> =
        pages.map { (page, title, about) -> SettingsHit(page, resources.getString(title), about, row = false) } +
            sections.map { (title, about) -> resources.getString(title).let { SettingsHit(null, it, about, within = it) } } +
            rows.map { (page, title, about) -> SettingsHit(page, resources.getString(title), about) } +
            styled.map { (page, title, setting) -> SettingsHit(page, resources.getString(title), setting.doc.substringBefore(". ").substringBefore(": \"")) } +
            spoken.map { s -> SettingsHit(null, resources.getString(s.title), listOfNotNull(s.about, s.hint?.let(resources::getString)).joinToString(" "), within = s.within?.let(resources::getString)) }

    @StringRes
    fun nameOf(page: SettingsPage?): Int =
        when (page) {
            null -> R.string.settings_search_voice
            SettingsPage.Settings -> R.string.settings_title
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
