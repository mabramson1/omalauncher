package dev.omalauncher.theme

import androidx.compose.runtime.Immutable

/**
 * [key] is what agents and users write in style.toml, so renaming one takes a
 * migration (see [StyleFile.MIGRATIONS]).
 */
@Immutable
sealed class Setting<T>(
    val key: String,
    val default: T,
    val doc: String,
) {
    abstract fun decode(value: Any): T

    class Flag(
        key: String,
        default: Boolean,
        doc: String,
    ) : Setting<Boolean>(key, default, doc) {
        override fun decode(value: Any) = value as? Boolean ?: throw IllegalArgumentException("takes true or false")
    }

    class Number(
        key: String,
        default: Double,
        val range: ClosedFloatingPointRange<Double>,
        doc: String,
    ) : Setting<Double>(key, default, doc) {
        override fun decode(value: Any): Double {
            val v = value as? Double
            require(v != null && v in range) { "takes a number from ${Toml.format(range.start)} to ${Toml.format(range.endInclusive)}" }
            return v
        }
    }

    class Name(
        key: String,
        doc: String,
    ) : Setting<String?>(key, null, doc) {
        override fun decode(value: Any): String? = nonBlank(value, "takes a name in quotes")
    }

    class Count(
        key: String,
        default: Int,
        val range: IntRange,
        doc: String,
    ) : Setting<Int>(key, default, doc) {
        override fun decode(value: Any): Int {
            val v = value as? Double
            require(v != null && v == Math.rint(v) && v.toInt() in range) { "takes a whole number from ${range.first} to ${range.last}" }
            return v.toInt()
        }
    }

    class Text(
        key: String,
        default: String,
        doc: String,
    ) : Setting<String>(key, default, doc) {
        override fun decode(value: Any): String = nonBlank(value, "takes text in quotes")
    }

    class Texts(
        key: String,
        doc: String,
        private val check: (String) -> String? = { null },
    ) : Setting<List<String>>(key, emptyList(), doc) {
        override fun decode(value: Any): List<String> {
            val list = value as? List<*> ?: throw IllegalArgumentException("takes a list of texts in quotes, [\"…\", \"…\"]")
            val texts = list.map { (it as? String)?.trim()?.takeIf(String::isNotEmpty) ?: throw IllegalArgumentException("takes a list of texts in quotes, [\"…\", \"…\"]") }
            for (t in texts) check(t)?.let { throw IllegalArgumentException("\"$t\": $it") }
            return texts
        }
    }

    class Choice(
        key: String,
        default: String,
        val options: List<String>,
        doc: String,
    ) : Setting<String>(key, default, doc) {
        override fun decode(value: Any): String {
            val v = (value as? String)?.trim()?.lowercase()
            require(v != null && v in options) { "takes ${options.joinToString(" or ") { "\"$it\"" }}" }
            return v
        }
    }

    class Picks(
        key: String,
        val options: List<String>,
        doc: String,
    ) : Setting<List<String>>(key, options, doc) {
        override fun decode(value: Any): List<String> {
            val picked = (value as? List<*>)?.map { (it as? String)?.trim()?.lowercase() }
            require(picked != null && picked.all { it in options }) {
                "takes a list of some of ${options.joinToString(", ") { "\"$it\"" }}, or []"
            }
            return options.filter { it in picked }
        }
    }

    protected fun nonBlank(
        value: Any,
        takes: String,
    ): String = (value as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException(takes)

    class Color(
        key: String,
        doc: String,
        val noneAllowed: Boolean = false,
    ) : Setting<String>(key, ColorSpec.THEME, doc) {
        override fun decode(value: Any): String {
            val v = (value as? String)?.trim()?.lowercase()
            require(v != null && ColorSpec.isValid(v, noneAllowed)) {
                "takes \"theme\"${if (noneAllowed) ", \"none\"" else ""}, a theme color (accent, red, color4, …) or \"#rrggbb\""
            }
            return v
        }
    }
}

object ColorSpec {
    const val THEME = "theme"
    const val NONE = "none"

    private val HEX = Regex("#[0-9a-f]{6}")

    val NAMES: Set<String> =
        buildSet {
            addAll(listOf("background", "foreground", "accent", "cursor", "muted", "selection", "selection_background", "selection_foreground"))
            addAll(listOf("light_foreground", "bright_foreground", "dark_foreground", "lighter_background", "dark_background", "darker_background"))
            for (c in listOf("red", "green", "yellow", "blue", "magenta", "purple", "cyan")) {
                add(c)
                add("bright_$c")
            }
            addAll(listOf("orange", "brown"))
            for (i in 0..15) add("color$i")
        }

    fun isValid(
        v: String,
        noneAllowed: Boolean,
    ) = v == THEME || (noneAllowed && v == NONE) || v in NAMES || HEX.matches(v)
}

@Immutable
class Style(
    private val values: Map<String, Any?> = emptyMap(),
) {
    @Suppress("UNCHECKED_CAST")
    operator fun <T> get(setting: Setting<T>): T = if (setting.key in values) values[setting.key] as T else setting.default

    fun <T> with(
        setting: Setting<T>,
        value: T,
    ) = Style(values + (setting.key to value))

    fun <T, S : Setting<T>> with(
        settings: List<S>,
        value: (S) -> T,
    ) = settings.fold(this) { acc, s -> acc.with(s, value(s)) }

    fun <T : Any> common(settings: List<Setting<T>>): T? = settings.map { this[it] }.distinct().singleOrNull()

    override fun equals(other: Any?) = other is Style && StyleFile.ALL.all { this[it] == other[it] }

    override fun hashCode() = StyleFile.ALL.map { this[it] }.hashCode()

    fun reset(settings: List<Setting<*>>): Style = Style(values - settings.map { it.key }.toSet())

    fun differs(settings: List<Setting<*>>): Boolean = settings.any { this[it] != it.default }

    fun changed(other: Style) = StyleFile.ALL.filter { this[it] != other[it] }.map { it.key }.toSet()

    companion object {
        const val GLASS = 0.88

        val THEME = Setting.Name("theme", "The Omarchy theme, by its directory name in ~/.local/share/omarchy/themes or ~/.config/omarchy/themes (yours win).")
        val BACKGROUND = Setting.Name("background", "A file name from the theme's backgrounds/ or ~/.config/omarchy/backgrounds/<theme>/. Home doesn't show it while wallpaper names an animated one. Unset: the theme's first.")

        val APP_TILES = Setting.Flag("home.app-tiles", true, "Apps on home in a tile like a widget; false draws bare icons on the wallpaper.")
        val APP_NAMES = Setting.Flag("home.app-names", true, "Names under home's apps and folders once a cell is tall enough; false shows only their icons, at any size.")
        val ICON_SIZE = Setting.Number("home.icon-size", 1.0, 0.6..1.3, "How big home's app and folder icons are in their cells: 1 as always, 0.8 smaller.")

        val LABEL_SIZE = Setting.Number("home.label-size", 1.0, 0.8..1.6, "How big the names under home's apps and folders are: 1 as always.")

        val BAR_SIZE = Setting.Number("home.bar-size", 1.0, 0.8..1.5, "How big the prompt bar is: 1 as always.")

        val BAR_RAISE = Setting.Number("home.bar-raise", 0.0, 0.0..120.0, "Space in dp kept free under the prompt bar, to bring it closer to the thumb.")

        val STRIP_SIZE = Setting.Number("home.strip-size", 1.0, 0.7..1.5, "How big the strip of recently used apps is: 1 as always.")

        val STRIP_PLACE = Setting.Choice("home.strip-place", "above", listOf("above", "below"), "Where the strip of recently used apps sits: \"above\" the prompt bar or \"below\" it.")

        val RECENT_APPS = Setting.Flag("home.recent-apps", true, "The strip of recently used apps above the prompt bar; what it shows is strip.owl in the widgets folder.")
        val APP_ANIMATION = Setting.Flag("home.app-animation", false, "Android apps open with an animation, growing out of where they were tapped; false opens them instantly. The launcher's own screens and owl apps always open instantly.")
        val EMPTY_PAGE_LEFT = Setting.Flag("home.empty-page-left", true, "The empty page left of home's leftmost, inviting a new face; false ends home at its own first page.")
        val EMPTY_PAGE_RIGHT =
            Setting.Flag(
                "home.empty-page-right",
                true,
                "The empty page after home's last, for new tiles; false shows it only while a tile is carried, to drop it on.",
            )
        val PARALLAX = Setting.Flag("home.parallax", true, "The wallpaper slides a little as home's pages are swiped, the Android wallpaper too; false holds it still, centered.")
        val PAGE_TURN = Setting.Choice("home.page-turn", "flat", listOf("flat", "curl"), "How home's pages turn when swiped: \"flat\" slides them across, \"curl\" bends the sheet over a spine.")
        val HOME_PAGE = Setting.Count("home.home-page", 1, -99..99, "The page home opens on and Home returns to: 1 is the first page of tiles, 0 the face left of it, -1 the one left of that. A number with no page of its own takes the first page after it, or the last page when it is past them all.")
        val COLUMNS = Setting.Count("home.columns", 6, 4..9, "Columns of home's grid. Fewer make bigger cells, and apps show their names under their icons once a cell is tall enough.")
        val FORCE_SINGLE_PAGE =
            Setting.Flag(
                "home.single-page",
                false,
                "One page even on a screen shaped like an unfolded foldable's; false shows two there, auto-detected from the screen's shape and width.",
            )
        val COVER_SCREEN =
            Setting.Flag(
                "home.cover-screen",
                true,
                "An upright grid and the bar below it on a foldable's cover screen, whose window is wider than tall while the phone stands upright; false turns the grid on its side there as in a phone's landscape.",
            )
        val UNFOLDED_LAYOUT =
            Setting.Flag(
                "home.unfolded-layout",
                false,
                "A home of its own on a foldable's unfolded inner screen, one wide page whose tiles can span the hinge, kept under [unfolded] in home/layout.toml; it starts from home's pages side by side. False shows home's pages there as home.single-page says.",
            )
        val UNFOLDED_COLUMNS = Setting.Count("home.unfolded-columns", 12, 6..12, "Columns of the unfolded inner screen's grid, with home.unfolded-layout.")

        val GAPS_IN = Setting.Number("widgets.gaps-in", 6.0, 0.0..24.0, "Space in dp between two of home's widgets (all of it, unlike Hyprland's gaps_in, which each window has on its side).")
        val GAPS_OUT = Setting.Number("widgets.gaps-out", 6.0, 0.0..48.0, "Space in dp from home's widgets, the strip and the prompt bar to the screen's edges.")
        val TILE_OPACITY =
            Setting.Number(
                "widgets.opacity",
                GLASS,
                0.0..1.0,
                "How much widgets, terminal widgets among them, the prompt bar and the rails cover the wallpaper: 0 clear, 1 solid. The system bars' bands have their own.",
            )
        val TILE_FROST = Setting.Flag("widgets.frost", false, "The wallpaper behind widgets, the prompt bar and the rails blurred, like frosted glass, under widgets.opacity's tint.")

        val FROST_STRENGTH = Setting.Number("widgets.frost-strength", 24.0, 4.0..48.0, "How far widgets.frost blurs the wallpaper, in dp.")
        val TILE_BORDER_WIDTH = Setting.Number("widgets.border-width", 2.0, 0.0..8.0, "How thick widgets' outlines are, in dp. 0 draws none, but the focused one's.")
        val TILE_BORDER = Setting.Color("widgets.border", "The outline of widgets, the prompt bar and the rails: \"theme\" is the theme's border color.")
        val TILE_BORDER_FOCUSED = Setting.Color("widgets.border-focused", "The outline of the widget in use or being arranged: \"theme\" is the theme's accent.")

        val SCREEN_GAPS_OUT = Setting.Number("screens.gaps-out", 6.0, 0.0..48.0, "Space in dp from full-screen panels (settings, style, the stores) to the screen's edges.")
        val SCREEN_BORDER_WIDTH = Setting.Number("screens.border-width", 2.0, 0.0..8.0, "How thick full-screen panels' outlines are, in dp.")
        val SCREEN_WRAP = Setting.Flag("screens.wrap", false, "Full-screen panels (settings, style, the stores) fill the screen to its edges, their outline running along its rounded corners, instead of sitting screens.gaps-out in from them.")

        val KEYBAR_GAPS_OUT = Setting.Number("keybar.gaps-out", 6.0, 0.0..48.0, "Space in dp from the terminal key bar's frame to the screen's sides and the keyboard.")
        val KEYBAR_BORDER_WIDTH = Setting.Number("keybar.border-width", 2.0, 0.0..8.0, "How thick the terminal key bar's frame is, in dp. 0 draws none.")

        val MONOCHROME_ICONS = Setting.Flag("icons.monochrome", false, "App icons as silhouettes in the accent color, as on Omarchy, rather than in their own colors.")
        val ICON_PACK = Setting.Name("icons.pack", "An installed icon pack's package name (Arcticons: \"com.donnnno.arcticons\") whose icons Android apps take; apps it doesn't cover keep their own. Unset: apps' own icons. Works with icons.monochrome.")

        const val SMOOTH_ICONS = "smooth"
        const val PIXEL_ICONS = "pixel"
        val ICON_STYLE = Setting.Choice("icons.style", SMOOTH_ICONS, listOf(SMOOTH_ICONS, PIXEL_ICONS), "The launcher's own icons (buttons, weather, files, editor, voice and the app store) and its widgets': \"smooth\" as they always were, \"pixel\" drawn in pixels. Other apps' icons stay as they are.")

        val CORNER_SCALE = Setting.Number("corners.scale", 0.0, 0.0..2.0, "Multiplies every frame's corner radius: 0 square (Omarchy), 0.5 soft, 1 round like stock Android.")

        val STATUS_BAR = Bar("status-bar", "Android's status bar at the top of home")
        val STATUS_BAR_SHOWN = Setting.Flag("status-bar.shown", true, "Android's status bar on home; false hides it until a swipe down from the top edge.")
        val NAVIGATION_BAR = Bar("navigation-bar", "Android's gesture or button bar on home")

        const val SYSTEM_FONT = "system"

        val WALLPAPER =
            Setting.Name(
                "wallpaper",
                "An animated wallpaper on home in place of the background: a wallpaper \"name\" { } file's name in ~/.config/omalauncher/widgets, like \"wallpaper-aurora.owl\". Leave it out to show an image, which background picks. It shows once the launcher is Android's wallpaper, which only the user can set (settings › style › wallpaper).",
            )
        val LOCK_WALLPAPER =
            Setting.Name(
                "lock-wallpaper",
                "The lock screen's wallpaper: an animated one's file name, like \"wallpaper-aurora.owl\"; \"background\" for the image background picks; or the file name of another image from the folders background takes them from. Unset: the same as home. It shows once the launcher is Android's wallpaper on the lock screen too, which only the user can set (settings › style › wallpaper).",
            )

        val FONT = Setting.Text("font", SYSTEM_FONT, "The font family of the launcher's text and widgets: \"system\" is Android's monospace; fc-list :spacing=100 lists those Linux has.")
        val TERMINAL_FONT = Setting.Text("terminal.font", "JetBrains Mono", "The terminals' font family; fc-list :spacing=100 lists those installed.")
        val TERMINAL_TEXT = Setting.Number("terminal.text", 12.0, 6.0..32.0, "The terminals' em size in dp, before Android's font size: 10 smaller, 12 default, 14 larger.")
        val TERMINAL_BUILT_IN =
            Setting.Flag(
                "terminal.built-in",
                true,
                "New terminal windows in the launcher's own terminal rather than foot: the phone's keyboard as in any app, the theme and font set directly. false opens them in foot instead; foot stays installed either way, and terminals already open stay as they are.",
            )
        val TERMINAL_SUGGESTIONS = Setting.Flag("terminal.keyboard-suggestions", true,"The terminals' input as a normal text field, so the keyboard can suggest words and clipboard items, glide-type and dictate; false hides these but passes raw keys. Text reaches the terminal a word at a time. Takes effect when the keyboard next opens.")

        val TERMINAL_SPLASH =
            Setting.Picks(
                "terminal.splash",
                listOf("torus", "ripples", "warp"),
                "The animations the launcher's own terminal plays while an app opens, one picked at random each time; [] plays none and leaves the screen blank until the app draws.",
            )

        val KEYBOARD_BUTTON =
            Setting.Flag(
                "window.keyboard-button",
                true,
                "The ⌨ button in the corner of terminals and Linux apps, which shows or hides the phone's keyboard. Without it, a tap on the line with the cursor opens the keyboard (anywhere in the launcher's own terminal) and Android's back closes it.",
            )

        val SWIPE_UP =
            Setting.Text(
                "gestures.swipe-up",
                "drawer.owl",
                "The app drawer, which swiping up opens: a panel's file name in ~/.config/omalauncher/widgets, by default drawer.owl; \"none\" leaves only tapping the bar to open drawer.owl. One that's gone or doesn't compile falls back to drawer.owl, then to .stock-drawer.owl, the drawer as it ships.",
            )
        private const val GESTURE_ACTIONS =
            "\"none\" nothing, a panel's file name in ~/.config/omalauncher/widgets (\"my-panel.owl\") that panel, \"notifications\" or \"quick-settings\" Android's own, \"lock\" locks the screen (the launcher from GitHub and F-Droid, once its accessibility service is on in settings › gestures), \"drawer\" the app drawer, \"voice\" voice mode, \"settings\" the launcher's settings, \"run:<command>\" a command in a Linux terminal, \"ask:<prompt>\" the default agent with that prompt, and an app's key, as widgets get it from android.drawer (\"a:com.android.settings/.Settings\"), or \"app:<package>\" opens the app; a panel or app that's gone, or a panel that doesn't compile, does nothing."
        val SWIPE_DOWN = Setting.Text("gestures.swipe-down", "none", "What swiping down on home opens: $GESTURE_ACTIONS")
        val SWIPE_DOWN_LEFT =
            Setting.Text(
                "gestures.swipe-down-left",
                "same",
                "What a swipe down that starts on the left half of the screen opens instead: \"same\" what swipe-down does, or anything swipe-down takes.",
            )
        val SWIPE_DOWN_RIGHT =
            Setting.Text(
                "gestures.swipe-down-right",
                "same",
                "What a swipe down that starts on the right half of the screen opens instead: \"same\" what swipe-down does, or anything swipe-down takes.",
            )
        val SWIPE_RIGHT =
            Setting.Text(
                "gestures.swipe-right",
                "app:com.google.android.googlequicksearchbox",
                "What swiping right on home's first page brings in: an app (its key, or \"app:<package>\") as a page of its own that follows the finger, by default the Google app with its Discover feed, or anything else swipe-down takes. With live apps on in settings › gestures the app runs inside that page.",
            )
        val DOUBLE_TAP = Setting.Text("gestures.double-tap", "none", "What a double tap on home does where no tile or face takes the taps: $GESTURE_ACTIONS")
        val TWO_FINGER_UP = Setting.Text("gestures.two-finger-up", "none", "What swiping up with two fingers on home does: $GESTURE_ACTIONS")
        val TWO_FINGER_DOWN = Setting.Text("gestures.two-finger-down", "none", "What swiping down with two fingers on home does: $GESTURE_ACTIONS")
        val PINCH = Setting.Text("gestures.pinch", "none", "What pinching two fingers together on home does: $GESTURE_ACTIONS")
        val GESTURE_SENSITIVITY = Setting.Number("gestures.sensitivity", 1.0, 0.5..2.0, "How easily home's swipes and drags count: 1 as always, 2 after half the way, 0.5 after twice the way.")

        val EDGE_STRIP = Setting.Number("gestures.edge-strip", 26.0, 16.0..56.0, "How tall the strip along the bottom of a live app's page or panel is, in dp: it leaves the app, and a double tap on it fills the screen.")

        val HAPTICS = Setting.Choice("gestures.haptics", "normal", listOf("off", "light", "normal", "strong"), "How strongly the launcher answers a touch with a buzz: \"normal\" is the phone's own.")

        val PEN_TAP = Setting.Text("gestures.pen-tap", "none", "What a tap on home with a stylus's button held does: $GESTURE_ACTIONS")

        val PEN_CLICK = Setting.Text("gestures.pen-click", "none", "What a click of an S Pen's button in the air does while home is in front: $GESTURE_ACTIONS")

        val PEN_DOUBLE_CLICK = Setting.Text("gestures.pen-double-click", "none", "What a double click of an S Pen's button in the air does while home is in front: $GESTURE_ACTIONS")

        val DRAWER_COLUMNS = Setting.Count("drawer.columns", 0, 0..9, "Columns of the app drawer: 0 fits them to the screen's width. For drawer.owl as it ships; one of your own reads them from android.drawer.")

        val DRAWER_SORT = Setting.Choice("drawer.sort", "name", listOf("name", "used", "new"), "The order of the app drawer's apps: by \"name\", the last \"used\" first or the \"new\"est installs first.")

        val DRAWER_DENSITY = Setting.Choice("drawer.density", "normal", listOf("compact", "normal", "roomy"), "How much space the app drawer's apps take.")

        val BOX_RATE = Setting.Choice("live-apps.rate", "screen", listOf("screen", "60", "30", "15"), "How often an app in a box is drawn, in frames a second: \"screen\" as fast as the screen.")

        val BOXES_LIVE = Setting.Count("live-apps.at-once", 0, 0..6, "How many apps in boxes run at once: 0 all in sight. The ones over it show how they last looked until they're tapped.")

        val BOX_TRIM_TOP = Setting.Number("live-apps.trim-top", 0.0, 0.0..0.35, "How much of an app's top a new box cuts off: 0.1 is a tenth. Each box can be adjusted after.")

        val BOX_TRIM_BOTTOM = Setting.Number("live-apps.trim-bottom", 0.0, 0.0..0.35, "How much of an app's bottom a new box cuts off: 0.1 is a tenth. Each box can be adjusted after.")

        val BOX_TINT = Setting.Number("live-apps.tint", 1.0, 0.1..1.0, "How strongly a box's gray, theme or inverted colors cover the app's own.")

        val BOX_IDLE = Setting.Choice("live-apps.idle", "run", listOf("run", "freeze"), "What an app in a box does when nobody touches home for live-apps.idle-after minutes: \"run\" on, or \"freeze\" to a picture until it's tapped.")

        val BOX_IDLE_AFTER = Setting.Count("live-apps.idle-after", 5, 1..60, "Minutes without a touch before live-apps.idle.")

        val FRAME_RATE = Setting.Choice("performance.frame-rate", "auto", listOf("auto", "max", "60"), "How often home is drawn: \"auto\" the screen's highest rate while something is touched or moves and Android's choice otherwise, \"max\" the highest all the time home is in front, \"60\" no more than 60 a second. Battery saver and Android's motion smoothness setting still count.")

        val ANIMATION_SPEED = Setting.Choice("performance.animations", "normal", listOf("off", "fast", "normal", "slow"), "How fast the launcher's own animations run, on top of Android's animator scale.")

        val AUTO_PRESET = Setting.Flag("performance.auto", false, "The performance presets switch by themselves: performance.auto-charging's on the charger, battery's from performance.auto-below percent down. Your own settings stay as they are and count the rest of the time.")

        val AUTO_CHARGING = Setting.Choice("performance.auto-charging", "max", listOf("own", "balanced", "max"), "Which preset counts on the charger with performance.auto: \"own\" your settings.")

        val AUTO_BELOW = Setting.Count("performance.auto-below", 20, 0..100, "From how many percent down the battery preset counts with performance.auto; 0 never.")

        val COMPILE_UPDATES = Setting.Flag("performance.compile-updates", false, "Has Android compile a new version of the launcher when it first starts, instead of some night on the charger. Home restarts once.")

        val ON_BATTERY = Setting.Choice("performance.on-battery", "full", listOf("full", "less"), "How often widgets look for news while the phone isn't charging: \"full\" as they ask, \"less\" as seldom as with battery saver on.")

        val AGENTS_PHONE =
            Setting.Flag(
                "agents.phone",
                true,
                "Agents and scripts in Linux may read the phone's Android sources (omalauncher android notifications, calendar, sms, ...) and act through widget actions (omalauncher do). Sending a text, replying to or pressing a notification's button, clearing them all and placing or deleting a call always wait for the user's allow in a notification.",
            )
        val AGENTS_TEXTS =
            Setting.Flag(
                "agents.texts",
                true,
                "Agents and scripts in Linux may read texts and the call log (omalauncher sms, omalauncher calls) and send a text, which always waits for the user's allow in a notification. Needs agents.phone too.",
            )
        val AGENTS_MCP =
            Setting.Flag(
                "agents.mcp",
                true,
                "The phone as an MCP server (omalauncher mcp), added to Claude Code and Codex in Linux as \"phone\": notifications, calendar, texts and widget actions as tools, with the same allow as agents.phone. Off removes it from them.",
            )
        val LIVE_UPDATES =
            Setting.Flag(
                "notifications.live",
                true,
                "Ongoing work (a background agent answering, the voice agent working in other apps, a saved screen task running) shows as a live update: in the status bar's chip and, on Samsung's One UI 8 or later, in the Now Bar on the lock screen. Android 16 or later.",
            )
        val LIVE_TIMER =
            Setting.Flag(
                "notifications.live-timer",
                true,
                "Live updates show how long the work has been running, as a clock that counts up in the notification and the Now Bar.",
            )
        val LIVE_STEPS =
            Setting.Flag(
                "notifications.live-steps",
                true,
                "While the voice agent works on the screen, its live update says what it's doing right then (opening an app, tapping a button, typing) instead of its last tool.",
            )
        val LIVE_SAMSUNG =
            Setting.Flag(
                "notifications.live-samsung",
                false,
                "On Samsung phones, live updates also carry One UI's own Now Bar card fields (title, line of text, pill text), which some One UI versions show as a richer card. Off sends only Android's standard live update.",
            )
        val AGENTS_BACKGROUND =
            Setting.Flag(
                "agents.background",
                true,
                "agent: <prompt> in routines, quick settings tiles and quick prompts runs the default agent without a terminal and brings its answer as a notification you can reply to, which continues the conversation.",
            )
        val LINK_PHONE =
            Setting.Flag(
                "link.phone",
                false,
                "A computer's browser on the same Wi-Fi (the address and pairing code are in settings, routines, agents & devices) and connected computers may read the phone's notifications, ask to reply to them or send a text (each waits for the user's allow on the phone), and swap the clipboard.",
            )
        val SCRUB_PHI =
            Setting.Flag(
                "agents.scrub-phi",
                true,
                "Takes patient details out of what the bar, quick prompts, gestures and widgets send to an agent: medical record and account numbers, dates of birth and other full dates, phone numbers, emails, SSNs, street addresses, names after Mr/Mrs/Ms/pt/patient, and ages over 89. A prompt that starts with \"!raw \" goes as typed. The agent's own terminal and voice mode aren't covered.",
            )
        val APP_SWIPE_UP =
            Setting.Flag(
                "home.app-swipe-up",
                true,
                "Swiping up from an app on home shows its shortcuts and menu, as a long press does, instead of the home swipe-up gesture.",
            )
        val QUICK_PROMPTS =
            Setting.Texts(
                "prompts.quick",
                "Prompts pinned above the bar while you type, each sent to the default agent with a tap: [\"summarize my day\", \"what's on my calendar\"]. + in that row pins what's typed; a long press on one takes it off.",
            )
        val STACK_ROTATE =
            Setting.Count(
                "home.stack-rotate",
                0,
                0..3600,
                "Seconds before a widget stack shows its next widget on its own; 0 leaves it on the one you picked. A swipe up or down on a stack, or a tap on its dots, turns it by hand.",
            )
        val ROUTINE_CUES =
            Setting.Flag(
                "routines.cues",
                true,
                "A short buzz when a routine with a page, dnd or hide starts (two taps) or ends (one), so a quiet phone or a changed home doesn't come as a surprise.",
            )
        val QUICK_TILES =
            Setting.Texts(
                "quick-settings.tiles",
                "What the three omalauncher tiles in Android's quick settings do, in order (add them by editing the quick settings panel): app:<package>, ask: <prompt>, agent: <prompt>, task: <a saved screen task>, run: <command>, sh: <command> (in Linux, no terminal), notify: <text>, drawer, voice, settings, lock or a panel's .owl. - leaves a tile unset. [\"ask: brief me on today\", \"sh: ~/bin/oncall-start\", \"drawer\"]",
            ) { if (it == "-") null else dev.omalauncher.system.HomeSchedule.actionProblem(it) }
        val HOME_SCHEDULE =
            Setting.Texts(
                "home.schedule",
                "Routines by day, time, place and what the phone is doing: which page home opens on, quiet hours, apps to hide, and things to do. A rule is words in any order: days (mon…sun, a range like mon-fri or a list like sat,sun, or daily, weekdays, weekends), a time range (08:00-17:30, may cross midnight), \"near <lat>,<lon> <distance>\" (400m or 2km), \"during <words>\" (while a calendar event's title or calendar has them, such as during amion), \"bluetooth <name>\" (while connected to that device), \"charging\", then what to do: \"page <n>\", \"dnd\" (needs notification access), \"hide <package>,<package>\" (left out of the drawer) and/or \"do <action>\" last, done once as the rule starts: app:<package>, ask: <prompt>, agent: <prompt> (answered as a notification), task: <a saved screen task>, run: <command> (in a terminal), sh: <command> (in Linux, no terminal), notify: <text>, drawer, voice or a panel's .owl. \"notified <words>\" makes a rule of the moment instead: its do runs for each new notification whose app or text has them. Words with spaces go in quotes. The first matching rule with a page picks the page, else home.home-page. [\"weekdays 08:00-17:30 page 2 dnd hide com.instagram.android\", \"during amion page 3\", \"bluetooth car do app:com.google.android.apps.maps\", \"notified STAT do ask: what does this page need from me?\"]",
                dev.omalauncher.system.HomeSchedule::problem,
            )
    }

    @Immutable
    class Bar(
        name: String,
        what: String,
    ) {
        val framed = Setting.Flag("$name.framed", false, "$what on a band of the tiles' glass; false leaves the bare wallpaper.")
        val background = Setting.Color("$name.background", "The band's color: \"theme\" is the theme's background, like the tiles.")
        val opacity = Setting.Number("$name.opacity", GLASS, 0.0..1.0, "How much the band covers the wallpaper: ${Toml.format(GLASS)} like the tiles by default (widgets.opacity), 1 solid.")
        val border = Setting.Color("$name.border", "The line on the band's side facing the widgets: \"theme\" follows widgets.border.", noneAllowed = true)
        val borderWidth = Setting.Number("$name.border-width", 2.0, 0.0..8.0, "How thick that line is, in dp; 0 draws none.")
        val all = listOf(framed, background, opacity, border, borderWidth)
    }
}

/**
 * Holds only what differs from the defaults. Keys it doesn't know are kept,
 * for a newer launcher (after a downgrade) or a typo the user can still see and fix.
 */
object StyleFile {
    /** The file's format. Bump it with a step in [MIGRATIONS] when a key is renamed or a value's meaning changes. */
    const val VERSION = 1
    const val VERSION_KEY = "version"

    /**
     * MIGRATIONS[n] turns a version n + 1 table into version n + 2, in place.
     * Adding a setting doesn't need one; renaming or reshaping one does, for
     * example `{ t -> t.remove("icons")?.let { t["icons.monochrome"] = it == "monochrome" } }`.
     */
    val MIGRATIONS: List<(MutableMap<String, Any>) -> Unit> = emptyList()

    val ALL: List<Setting<*>> =
        with(Style) {
            listOf(THEME, BACKGROUND, WALLPAPER, LOCK_WALLPAPER, FONT, APP_TILES, APP_NAMES, ICON_SIZE, LABEL_SIZE, BAR_SIZE, BAR_RAISE, STRIP_SIZE, STRIP_PLACE, RECENT_APPS, APP_ANIMATION, EMPTY_PAGE_LEFT, EMPTY_PAGE_RIGHT, PARALLAX, PAGE_TURN, HOME_PAGE, HOME_SCHEDULE, COLUMNS, FORCE_SINGLE_PAGE, COVER_SCREEN, UNFOLDED_LAYOUT, UNFOLDED_COLUMNS, GAPS_IN, GAPS_OUT, TILE_OPACITY, TILE_FROST, FROST_STRENGTH, TILE_BORDER_WIDTH, TILE_BORDER, TILE_BORDER_FOCUSED) +
                listOf(SCREEN_GAPS_OUT, SCREEN_BORDER_WIDTH, SCREEN_WRAP, KEYBAR_GAPS_OUT, KEYBAR_BORDER_WIDTH, MONOCHROME_ICONS, ICON_PACK, ICON_STYLE, CORNER_SCALE) +
                listOf(STATUS_BAR_SHOWN) + STATUS_BAR.all + NAVIGATION_BAR.all + listOf(TERMINAL_BUILT_IN, TERMINAL_FONT, TERMINAL_TEXT, TERMINAL_SUGGESTIONS, TERMINAL_SPLASH, KEYBOARD_BUTTON, SWIPE_UP, SWIPE_DOWN, SWIPE_DOWN_LEFT, SWIPE_DOWN_RIGHT, SWIPE_RIGHT, DOUBLE_TAP, TWO_FINGER_UP, TWO_FINGER_DOWN, PINCH, GESTURE_SENSITIVITY, EDGE_STRIP, HAPTICS, PEN_TAP, PEN_CLICK, PEN_DOUBLE_CLICK, DRAWER_COLUMNS, DRAWER_SORT, DRAWER_DENSITY, BOX_RATE, BOXES_LIVE, BOX_TRIM_TOP, BOX_TRIM_BOTTOM, BOX_TINT, BOX_IDLE, BOX_IDLE_AFTER, FRAME_RATE, ANIMATION_SPEED, ON_BATTERY, AUTO_PRESET, AUTO_CHARGING, AUTO_BELOW, COMPILE_UPDATES, APP_SWIPE_UP, STACK_ROTATE, ROUTINE_CUES, QUICK_PROMPTS, QUICK_TILES, SCRUB_PHI, AGENTS_PHONE, AGENTS_TEXTS, AGENTS_MCP, AGENTS_BACKGROUND, LIVE_UPDATES, LIVE_TIMER, LIVE_STEPS, LIVE_SAMSUNG, LINK_PHONE)
        }

    private val byKey = ALL.associateBy { it.key }

    /** A file without a version was written by hand against the current defaults.toml; one below 1 reads as the first. */
    fun versionOf(table: Map<String, Any>) = ((table[VERSION_KEY] as? Double)?.toInt() ?: VERSION).coerceAtLeast(1)

    /** A newer one (after a downgrade) is left as it is. */
    fun migrate(table: MutableMap<String, Any>) {
        var v = versionOf(table)
        while (v < VERSION) {
            MIGRATIONS[v - 1](table)
            v++
        }
        table[VERSION_KEY] = maxOf(v, VERSION).toDouble()
    }

    class Decoded(
        val style: Style,
        val problems: List<String>,
    )

    fun decode(
        table: Map<String, Any>,
        previous: Style = Style(),
    ): Decoded {
        val values = HashMap<String, Any?>()
        val problems = ArrayList<String>()
        for ((key, value) in table) {
            if (key == VERSION_KEY) continue
            val setting = byKey[key]
            if (setting == null) {
                problems += "$key: not a setting; see defaults.toml"
                continue
            }
            try {
                values[key] = setting.decode(value)
            } catch (e: IllegalArgumentException) {
                values[key] = previous[setting]
                problems += "$key: ${e.message}; keeping ${previous[setting]?.let(Toml::format) ?: "it unset"}"
            }
        }
        return Decoded(Style(values), problems)
    }

    fun encode(
        table: Map<String, Any>,
        style: Style,
    ): LinkedHashMap<String, Any> {
        val out = LinkedHashMap<String, Any>()
        out[VERSION_KEY] = (table[VERSION_KEY] as? Double) ?: VERSION.toDouble()
        for ((k, v) in table) if (k != VERSION_KEY && k !in byKey) out[k] = v
        for (setting in ALL) style[setting]?.takeIf { it != setting.default }?.let { out[setting.key] = it }
        return out
    }

    const val HEADER =
        "# The launcher's style. The Style menu writes it too; settings left out have\n" +
            "# their default, and defaults.toml next to this file lists them all.\n" +
            "# Changes show on the phone within a second; errors.txt says what was ignored.\n\n"

    fun defaultsText(): String =
        buildString {
            append("# Every setting style.toml takes, at its default. Copy what you want to change into\n")
            append("# style.toml next to this file. The launcher rewrites this file on updates.\n\n")
            append("$VERSION_KEY = $VERSION\n")
            var section = ""
            for (setting in ALL) {
                val s = setting.key.substringBefore('.', "")
                if (s != section) {
                    section = s
                    append("\n[").append(s).append("]\n")
                } else {
                    append('\n')
                }
                append("# ").append(setting.doc).append('\n')
                val name = setting.key.substringAfter('.')
                val default = setting.default
                if (default == null) append("# ").append(name).append(" = \"…\"\n") else append(name).append(" = ").append(Toml.format(default)).append('\n')
            }
        }
}
