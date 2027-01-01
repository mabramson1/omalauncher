package dev.omalauncher.ui.home

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import dev.omalauncher.ScreenAgent
import dev.omalauncher.ui.settings.About
import dev.omalauncher.ui.settings.AppPickDialog
import dev.omalauncher.ui.settings.ChoiceOption
import dev.omalauncher.ui.settings.Heading
import dev.omalauncher.ui.settings.NumberSlider
import dev.omalauncher.ui.settings.PageReset
import dev.omalauncher.ui.settings.PageSettings
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.system.SystemShade
import dev.omalauncher.ui.ScreenAccessRow
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.widgets.WidgetEngine
import dev.omalauncher.widgets.WidgetSpec
import dev.omalauncher.widgets.editWidgetCommand
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import dev.omalauncher.SettingsPage
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import dev.omalauncher.ui.BelowAnchorEnd
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.ChoicePopup
import dev.omalauncher.ui.Glyph
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.Symbol
import dev.omalauncher.ui.TextAlignEnd
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.landsOn
import dev.omalauncher.ui.PanelSearchField
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.TextDialog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState

/** Kept in style.toml, so agents can set them too. */
class Gestures(
    internal val context: Context,
    private val style: StyleStore,
    private val appLabel: (key: String) -> String?,
) {
    var swipeUp: String
        get() = LauncherStyle.style[Style.SWIPE_UP]
        set(choice) = style.update { it.with(Style.SWIPE_UP, choice) }

    var swipeDown: String
        get() = LauncherStyle.style[Style.SWIPE_DOWN]
        set(choice) = style.update { it.with(Style.SWIPE_DOWN, choice) }

    var swipeDownLeft: String
        get() = LauncherStyle.style[Style.SWIPE_DOWN_LEFT]
        set(choice) = style.update { it.with(Style.SWIPE_DOWN_LEFT, choice) }

    var swipeDownRight: String
        get() = LauncherStyle.style[Style.SWIPE_DOWN_RIGHT]
        set(choice) = style.update { it.with(Style.SWIPE_DOWN_RIGHT, choice) }

    var swipeRight: String
        get() = LauncherStyle.style[Style.SWIPE_RIGHT]
        set(choice) = style.update { it.with(Style.SWIPE_RIGHT, choice) }

    var doubleTap: String
        get() = LauncherStyle.style[Style.DOUBLE_TAP]
        set(choice) = style.update { it.with(Style.DOUBLE_TAP, choice) }

    var twoFingerUp: String
        get() = LauncherStyle.style[Style.TWO_FINGER_UP]
        set(choice) = style.update { it.with(Style.TWO_FINGER_UP, choice) }

    var twoFingerDown: String
        get() = LauncherStyle.style[Style.TWO_FINGER_DOWN]
        set(choice) = style.update { it.with(Style.TWO_FINGER_DOWN, choice) }

    var pinch: String
        get() = LauncherStyle.style[Style.PINCH]
        set(choice) = style.update { it.with(Style.PINCH, choice) }

    var penTap: String
        get() = LauncherStyle.style[Style.PEN_TAP]
        set(choice) = style.update { it.with(Style.PEN_TAP, choice) }

    var penClick: String
        get() = LauncherStyle.style[Style.PEN_CLICK]
        set(choice) = style.update { it.with(Style.PEN_CLICK, choice) }

    var penDoubleClick: String
        get() = LauncherStyle.style[Style.PEN_DOUBLE_CLICK]
        set(choice) = style.update { it.with(Style.PEN_DOUBLE_CLICK, choice) }

    internal val hasPen: Boolean
        get() = context.getSystemService(InputManager::class.java).let { all -> all.inputDeviceIds.any { all.getInputDevice(it)?.supportsSource(InputDevice.SOURCE_STYLUS) == true } }

    val canLock: Boolean get() = ScreenAgent.declared(context)

    internal val swipesDown: Boolean get() = HomeHalf.entries.any { swipeDownOn(it) != NONE }

    internal fun swipeDownOn(half: HomeHalf): String =
        half.choice(
            when (half) {
                HomeHalf.Left -> swipeDownLeft
                HomeHalf.Right -> swipeDownRight
            },
            swipeDown,
        )

    fun label(choice: String): String? {
        if (choice == SAME) return context.getString(R.string.gestures_same)
        if (choice == SystemShade.SPLIT) return context.getString(R.string.gestures_split_shade)
        return when (val action = GestureAction.parse(choice)) {
            GestureAction.Nothing -> context.getString(R.string.gestures_nothing)
            GestureAction.Lock -> if (canLock) context.getString(R.string.gestures_lock) else choice
            GestureAction.Drawer -> context.getString(R.string.gestures_drawer)
            GestureAction.Voice -> context.getString(R.string.gestures_voice)
            GestureAction.Settings -> context.getString(R.string.gestures_settings)
            is GestureAction.Shade -> context.getString(if (action.shade == SystemShade.Notifications) R.string.permissions_notifications else R.string.gestures_quick_settings)
            is GestureAction.App -> context.getString(R.string.gestures_open_label, appLabel(action.app) ?: action.app)
            is GestureAction.Listed -> appLabel(action.key)
            is GestureAction.Command -> context.getString(R.string.gestures_run_label, action.command)
            is GestureAction.Prompt -> context.getString(R.string.gestures_ask_label, action.prompt)
            is GestureAction.Panel -> null
        }
    }

    fun forget(panel: String) {
        if (swipeUp == panel) swipeUp = Style.SWIPE_UP.default
        if (swipeDown == panel) swipeDown = Style.SWIPE_DOWN.default
        if (swipeDownLeft == panel) swipeDownLeft = Style.SWIPE_DOWN_LEFT.default
        if (swipeDownRight == panel) swipeDownRight = Style.SWIPE_DOWN_RIGHT.default
        if (swipeRight == panel) swipeRight = Style.SWIPE_RIGHT.default
        if (doubleTap == panel) doubleTap = Style.DOUBLE_TAP.default
        if (twoFingerUp == panel) twoFingerUp = Style.TWO_FINGER_UP.default
        if (twoFingerDown == panel) twoFingerDown = Style.TWO_FINGER_DOWN.default
        if (pinch == panel) pinch = Style.PINCH.default
    }

    init {
        // Launchers before style.toml kept swipe up in preferences; moved over once, and left there for a downgrade.
        val prefs = LauncherData.prefs(context)
        if (!prefs.getBoolean(MOVED, false)) {
            if (prefs.getString(OLD_SWIPE_UP, null) == NONE) swipeUp = NONE
            prefs.edit { putBoolean(MOVED, true) }
        }
    }

    companion object {
        const val NONE = "none"
        const val LOCK = "lock"
        const val SAME = "same"
        private const val OLD_SWIPE_UP = "gesture_swipe_up"
        private const val MOVED = "gestures_in_style"
    }
}

internal enum class HomeHalf {
    Left,
    Right,
    ;

    fun choice(
        own: String,
        both: String,
    ): String {
        val picked = if (own == Gestures.SAME) both else own
        return if (picked != SystemShade.SPLIT) picked else (if (this == Left) SystemShade.Notifications else SystemShade.QuickSettings).action
    }

    companion object {
        fun at(
            x: Float,
            width: Int,
        ) = if (x < width / 2f) Left else Right
    }
}

internal fun Runtime.panelOf(choice: String) = choice.takeIf { it != Gestures.NONE }?.takeIf { widgets.panelInstance(it) != null }

internal fun Runtime.openSystemShade(
    shade: SystemShade,
    state: LauncherState,
) {
    if (!shade.open(gestures.context, ScreenAgent::perform) && gestures.canLock && !ScreenAgent.on) state.show(SettingsPage.Permissions)
}

internal fun Runtime.gestureLabel(choice: String): String =
    gestures.label(choice)
        ?: widgets.panels().firstOrNull { it.file.name == choice }?.let(::panelName)
        ?: if (widgets.allLoaded && androidApps.listed) gestures.context.getString(R.string.gestures_missing, choice.substringAfter(':')) else choice.removeSuffix(".owl")

internal fun Runtime.panelName(spec: WidgetSpec) =
    if (spec.file.name == WidgetEngine.DRAWER && spec.name == widgets.specs.firstOrNull { it.file.name == WidgetEngine.STOCK_DRAWER }?.name) {
        gestures.context.getString(R.string.gestures_app_drawer)
    } else {
        spec.name
    }

internal fun Runtime.gestureProblems(): List<Pair<String, List<String>>> {
    val context = gestures.context
    val drawer =
        widgets.drawerPanel()?.let { if (it == WidgetEngine.STOCK_DRAWER) context.getString(R.string.gestures_stock_drawer) else gestureLabel(it) }
            ?: context.getString(R.string.gestures_nothing)
    val drawerShows = context.getString(R.string.gestures_drawer_shows, drawer)
    val meanwhile =
        linkedMapOf(gestures.swipeUp to drawerShows, WidgetEngine.DRAWER to drawerShows) +
            HomeHalf.entries.map { gestures.swipeDownOn(it) to context.getString(R.string.gestures_swipe_down_nothing) } +
            (gestures.doubleTap to context.getString(R.string.gestures_double_tap_nothing))
    val panels =
        meanwhile.mapNotNull { (choice, what) ->
            val spec = widgets.panels().firstOrNull { it.file.name == choice && it.error != null } ?: return@mapNotNull null
            spec.file.name to listOf(context.getString(R.string.gestures_until_fixed, what, spec.error!!.lineSequence().first()))
        }
    val keys = widgets.specs.firstOrNull { it.file.name == WidgetEngine.KEYBAR && it.error != null }?.let { it.file.name to listOf(context.getString(R.string.gestures_keybar_until_fixed, it.error!!.lineSequence().first())) }
    val strip =
        widgets.specs.firstOrNull { it.file.name == WidgetEngine.STRIP && it.error != null && LauncherStyle.recentApps }
            ?.let { it.file.name to listOf(context.getString(R.string.gestures_strip_until_fixed, it.error!!.lineSequence().first())) }
    return panels + listOfNotNull(keys, strip)
}

@Composable
internal fun Modifier.drawerSwipe(
    state: LauncherState,
    enabled: Boolean = true,
): Modifier {
    val screenHeight = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    return draggable(
        orientation = Orientation.Vertical,
        enabled = enabled,
        state = rememberDraggableState { dy -> state.dragBy(-dy / screenHeight) },
        onDragStopped = { velocity -> state.settle(velocity) },
    )
}

private enum class HomeDrag { Undecided, Drawer, Pull, Action, Ignored }

private class DragTrack {
    var kind = HomeDrag.Undecided
    var half = HomeHalf.Left
    var moved = 0f
    var action: () -> Unit = {}
    var placed: LayoutCoordinates? = null

    fun startAt(at: Offset) {
        kind = HomeDrag.Undecided
        moved = 0f
        val here = placed?.takeIf { it.isAttached } ?: return
        half = HomeHalf.at(here.localToRoot(at).x, here.findRootCoordinates().size.width)
    }
}

@Composable
internal fun Modifier.homeSwipe(
    runtime: Runtime,
    state: LauncherState,
    enabled: Boolean = true,
): Modifier {
    val gestures = runtime.gestures
    val drawerShown by remember(state) { derivedStateOf { state.drawer.value > 0f } }
    // Box is inline in Compose: reading whether the drawer shows here would recompose all of home each time it opens or closes.
    val drags = gestures.swipeUp != Gestures.NONE || gestures.swipesDown || drawerShown
    val screenHeight = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val actionDrag = with(LocalDensity.current) { Reach.now.action.toPx() }
    val drag = remember { DragTrack() }
    // Compose drops a drag under way when its handler is replaced.
    return onPlaced { drag.placed = it }.draggable(
        orientation = Orientation.Vertical,
        enabled = enabled && drags,
        state =
            rememberDraggableState { dy ->
                if (drag.kind == HomeDrag.Undecided && dy != 0f) {
                    drag.kind =
                        when {
                            state.drawer.value > 0f -> HomeDrag.Drawer
                            dy < 0f && gestures.swipeUp != Gestures.NONE -> HomeDrag.Drawer
                            dy > 0f -> {
                                val choice = gestures.swipeDownOn(drag.half)
                                val panel = runtime.panelOf(choice)
                                val action = runtime.gestureAction(choice, state)
                                when {
                                    panel != null -> { state.pulled = panel; HomeDrag.Pull }
                                    action != null -> { drag.action = action; HomeDrag.Action }
                                    else -> HomeDrag.Ignored
                                }
                            }
                            else -> HomeDrag.Ignored
                        }
                }
                when (drag.kind) {
                    HomeDrag.Drawer -> state.dragBy(-dy / screenHeight)
                    HomeDrag.Pull -> state.pullBy(dy / screenHeight)
                    HomeDrag.Action -> {
                        drag.moved += dy
                        if (drag.moved >= actionDrag) {
                            drag.kind = HomeDrag.Ignored
                            drag.action()
                        }
                    }
                    else -> {}
                }
            },
        onDragStarted = { at ->
            drag.startAt(at)
            state.startPull()
        },
        onDragStopped = { velocity ->
            when (drag.kind) {
                HomeDrag.Drawer -> state.settle(velocity)
                HomeDrag.Pull -> state.settlePull(velocity)
                else -> {}
            }
            drag.kind = HomeDrag.Undecided
        },
    )
}

@Composable
internal fun Modifier.fingerGestures(
    runtime: Runtime,
    state: LauncherState,
    enabled: Boolean,
): Modifier {
    val gestures = runtime.gestures
    val choices = listOf(gestures.twoFingerUp, gestures.twoFingerDown, gestures.pinch)
    if (!enabled || choices.all { it == Gestures.NONE }) return this
    val travel = with(LocalDensity.current) { Reach.now.fingers.toPx() }
    val latest by rememberUpdatedState(choices)
    return pointerInput(runtime, state, travel) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var start: FingerSpread? = null
            var fired = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                val begun = start
                if (fired || begun != null) event.changes.forEach { it.consume() }
                if (fired) continue
                if (pressed.size < 2) {
                    if (begun != null) break
                    continue
                }
                val now = FingerSpread.of(pressed.map { it.position })
                if (begun == null) {
                    start = now
                    event.changes.forEach { it.consume() }
                    continue
                }
                val slot = FingerSpread.slot(begun, now, travel) ?: continue
                fired = true
                runtime.gestureAction(latest[slot], state)?.invoke()
            }
        }
    }
}

internal data class FingerSpread(
    val center: Offset,
    val span: Float,
) {
    companion object {
        const val UP = 0
        const val DOWN = 1
        const val PINCH = 2

        fun of(points: List<Offset>): FingerSpread {
            val center = Offset(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat())
            return FingerSpread(center, points.map { (it - center).getDistance() }.average().toFloat())
        }

        fun slot(
            from: FingerSpread,
            to: FingerSpread,
            travel: Float,
        ): Int? {
            val dy = to.center.y - from.center.y
            val ds = to.span - from.span
            return when {
                ds < -travel / 2 && ds < -0.35f * from.span -> PINCH
                kotlin.math.abs(dy) > travel && kotlin.math.abs(ds) < 0.25f * from.span + travel / 4 -> if (dy < 0) UP else DOWN
                else -> null
            }
        }
    }
}

@Composable
internal fun Modifier.pullSwipe(state: LauncherState): Modifier {
    val screenHeight = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val pushToClose =
        remember(state, screenHeight) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f || state.pull.value >= 1f) return Offset.Zero
                    state.pullBy(available.y / screenHeight)
                    return Offset(0f, available.y)
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || available.y >= 0f) return Offset.Zero
                    if (state.pull.value >= 1f) state.startPull()
                    state.pullBy(available.y / screenHeight)
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (state.pull.value >= 1f) return Velocity.Zero
                    state.settlePull(available.y)
                    return available
                }
            }
        }
    return nestedScroll(pushToClose).draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState { dy -> state.pullBy(dy / screenHeight) },
        onDragStarted = { state.startPull() },
        onDragStopped = { velocity -> state.settlePull(velocity) },
    )
}

@Composable
fun GesturesScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
    onAgent: (title: String, command: (bin: String) -> String) -> Unit,
    onStore: () -> Unit,
    onShare: (WidgetSpec) -> Unit,
    onLiveApps: () -> Unit,
) {
    val gestures = runtime.gestures
    val style = runtime.style
    val pen = remember { gestures.hasPen }
    val panels = runtime.widgets.panels().map { it.file.name to runtime.panelName(it).let { name -> if (it.program == null) stringResource(R.string.gestures_has_errors, name) else name } }
    val nothing = Gestures.NONE to stringResource(R.string.gestures_nothing)
    val same = Gestures.SAME to stringResource(R.string.gestures_same)
    val lock = if (gestures.canLock) listOf(Gestures.LOCK) else emptyList()
    val actions =
        (SystemShade.entries.map { it.action } + lock + listOf(GestureAction.DRAWER, GestureAction.VOICE, GestureAction.SETTINGS)).map { it to runtime.gestureLabel(it) } +
            listOf(
                GestureAction.APP to stringResource(R.string.gestures_app),
                GestureAction.LIVE to stringResource(R.string.gestures_live_panel),
                GestureAction.RUN to stringResource(R.string.gestures_run_command),
                GestureAction.ASK to stringResource(R.string.gestures_ask_agent),
            ) + panels.filterNot { it.first == WidgetEngine.DRAWER }
    OverlayPanel(stringResource(R.string.gestures_title), onDismiss, actions = { PageReset(style, PageSettings.gestures) }, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(LocalPanelScrollEnd.current)) {
        ActionRow(runtime, stringResource(R.string.gestures_swipe_up), panels + listOf(GestureAction.LIVE to stringResource(R.string.gestures_live_panel), nothing), gestures.swipeUp) { gestures.swipeUp = it }
        EditPanel(runtime, gestures.swipeUp, onAgent, onShare)
        val pens =
            if (!pen) {
                emptyList()
            } else {
                listOf(
                    Triple(R.string.gestures_pen_tap, gestures::penTap, listOf(nothing)),
                    Triple(R.string.gestures_pen_click, gestures::penClick, listOf(nothing)),
                    Triple(R.string.gestures_pen_double_click, gestures::penDoubleClick, listOf(nothing)),
                )
            }
        for ((label, choice, first) in listOf(
            Triple(R.string.gestures_swipe_down, gestures::swipeDown, listOf(nothing)),
            Triple(R.string.gestures_swipe_down_left, gestures::swipeDownLeft, listOf(same, nothing)),
            Triple(R.string.gestures_swipe_down_right, gestures::swipeDownRight, listOf(same, nothing)),
            Triple(R.string.gestures_swipe_right, gestures::swipeRight, listOf(nothing)),
            Triple(R.string.gestures_double_tap, gestures::doubleTap, listOf(nothing)),
            Triple(R.string.gestures_two_finger_up, gestures::twoFingerUp, listOf(nothing)),
            Triple(R.string.gestures_two_finger_down, gestures::twoFingerDown, listOf(nothing)),
            Triple(R.string.gestures_pinch, gestures::pinch, listOf(nothing)),
        ) + pens) {
            Spacer(Modifier.height(8.dp))
            val current = choice.get()
            ActionRow(runtime, stringResource(label), first + actions, current) { choice.set(it) }
            if (current == Gestures.LOCK && gestures.canLock) {
                ScreenAccessRow(
                    stringResource(R.string.gestures_lock_on),
                    stringResource(R.string.gestures_lock_off),
                    stringResource(R.string.gestures_lock_why),
                    Modifier.padding(start = 6.dp, top = 2.dp),
                )
            }
            EditPanel(runtime, current, onAgent, onShare)
            if (label == R.string.gestures_swipe_right) {
                LiveAppsSetting(runtime)
                BracketAction(stringResource(R.string.gestures_live_more), Palette.accent, Modifier.padding(start = 6.dp), onLiveApps)
            }
        }
        if (pen) About(stringResource(R.string.gestures_pen_hint))
        Heading(R.string.gestures_feel)
        NumberSlider(R.string.gestures_sensitivity, style, Style.GESTURE_SENSITIVITY, remember { mutableStateOf(null) })
        About(stringResource(R.string.gestures_sensitivity_hint))
        NumberSlider(R.string.gestures_edge_strip, style, Style.EDGE_STRIP, remember { mutableStateOf(null) })
        About(stringResource(R.string.gestures_edge_strip_hint))
        ChoiceOption(
            R.string.gestures_haptics,
            listOf(R.string.gestures_haptics_off to "off", R.string.gestures_haptics_light to "light", R.string.gestures_haptics_normal to "normal", R.string.gestures_haptics_strong to "strong"),
            Style.HAPTICS,
            style,
        )
        Spacer(Modifier.height(8.dp))
        BracketAction(stringResource(R.string.gestures_store), Palette.accent, Modifier.padding(start = 6.dp), onStore)
        BasicText(
            stringResource(R.string.gestures_hint),
            Modifier.padding(top = 12.dp, start = 14.dp, end = 14.dp),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        }
    }
}

@Composable
private fun EditPanel(
    runtime: Runtime,
    choice: String,
    onAgent: (title: String, command: (bin: String) -> String) -> Unit,
    onShare: (WidgetSpec) -> Unit,
) {
    val spec = runtime.widgets.panels().firstOrNull { it.file.name == choice } ?: return
    Row(
        Modifier.padding(start = 6.dp, top = 2.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PanelAction(stringResource(R.string.gestures_edit)) { onAgent("Edit ${spec.name}") { editWidgetCommand(it, spec) } }
        PanelAction(stringResource(R.string.gestures_share)) { onShare(spec) }
        BasicText(spec.file.name, Modifier.weight(1f).padding(start = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PanelAction(
    label: String,
    onClick: () -> Unit,
) {
    BasicText(
        "[ $label ]",
        Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        style = Mono.copy(color = Palette.accent),
    )
}

@Composable
private fun ActionRow(
    runtime: Runtime,
    label: String,
    choices: List<Pair<String, String>>,
    current: String,
    onSet: (String) -> Unit,
) {
    var asking by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val shown = if (choices.any { it.first == current }) choices else choices + (current to runtime.gestureLabel(current))
    GestureRow(label, shown, current) { picked ->
        if (picked in GestureAction.ASKS) asking = picked else onSet(picked)
    }
    when (asking) {
        GestureAction.APP ->
            AppPickDialog(runtime, onDismiss = { asking = null }) {
                asking = null
                onSet(it.key)
            }
        GestureAction.LIVE ->
            AppPickDialog(runtime, onDismiss = { asking = null }, offers = { it.runsLive }) { app ->
                asking = null
                scope.launch { onSet(runtime.widgets.addLivePanel(app)) }
            }
        GestureAction.RUN, GestureAction.ASK -> {
            val run = asking == GestureAction.RUN
            val action = GestureAction.parse(current)
            TextDialog(
                title = stringResource(if (run) R.string.gestures_command_title else R.string.gestures_prompt_title),
                initial = (if (run) (action as? GestureAction.Command)?.command else (action as? GestureAction.Prompt)?.prompt).orEmpty(),
                confirm = stringResource(R.string.gestures_set),
                onDismiss = { asking = null },
            ) { text ->
                asking = null
                if (text.isNotBlank()) onSet(GestureAction.write(if (run) GestureAction.Command(text.trim()) else GestureAction.Prompt(text.trim())))
            }
        }
    }
}

@Composable
internal fun AppChoiceDialog(
    runtime: Runtime,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val apps = runtime.androidApps.apps.sortedBy { it.label.lowercase() }
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.gestures_pick_app), style = Mono.copy(fontSize = TextSize.Title))
        PanelSearchField(query, { query = it }, stringResource(R.string.gestures_search_apps), autoFocus = false)
        val q = query.trim()
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(apps.filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) }, key = { it.key }) { app ->
                BasicText(
                    app.spoken,
                    Modifier.fillMaxWidth().clickable { onPick(app.key) }.padding(vertical = 10.dp),
                    style = Mono.copy(fontSize = TextSize.Item),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun GestureRow(
    label: String,
    choices: List<Pair<String, String>>,
    current: String,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val picked = choices.firstOrNull { it.first == current } ?: (current to stringResource(R.string.gestures_missing, current))
    Row(
        Modifier.landsOn(label).card(onClick = { open = !open }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, Modifier.weight(1f), style = Mono.copy(fontSize = TextSize.Item))
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    picked.second,
                    Modifier.padding(start = 12.dp).widthIn(max = 200.dp),
                    style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item, textAlign = TextAlignEnd),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Symbol(if (open) Glyph.ChevronUp else Glyph.ChevronDown, Palette.muted, Modifier.padding(start = 4.dp))
            }
            if (open) {
                ChoicePopup(
                    choices,
                    picked,
                    BelowAnchorEnd,
                    onDismiss = { open = false },
                    onPick = { onPick(it.first) },
                    label = { it.second },
                )
            }
        }
    }
}

