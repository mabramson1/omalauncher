package dev.omalauncher.ui.home

import dev.omalauncher.widgets.lang.OwlKind
import androidx.compose.runtime.getValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import dev.omalauncher.Runtime
import dev.omalauncher.SettingsPage
import dev.omalauncher.widgets.render.TileApp

class LauncherState {
    val drawer = Animatable(0f)

    var onSettings: (SettingsPage, Int) -> Unit = { _, _ -> }

    fun show(page: SettingsPage = SettingsPage.Settings) = onSettings(page, currentPage)

    var uninstalling by mutableStateOf<Pair<dev.omalauncher.linux.LinuxApp, dev.omalauncher.linux.AppRemoval>?>(null)

    var sharing by mutableStateOf<dev.omalauncher.widgets.WidgetSpec?>(null)

    var shared by mutableStateOf<String?>(null)

    var namingFolder by mutableStateOf(false)

    var homeMenuOpen by mutableStateOf(false)

    var pickingAppWidget by mutableStateOf(false)

    val side = Animatable(0f)

    private var sideFromOpen = false

    fun startSide() {
        sideFromOpen = side.targetValue > 0.5f
    }

    fun sideBy(fraction: Float) = scope.launch { side.snapTo((side.value + fraction).coerceIn(0f, 1f)) }

    fun settleSide(velocity: Float) {
        val fromOpen = sideFromOpen
        moveSide { if (sideOpens(side.value, velocity, fromOpen)) 1f else 0f }
    }

    fun closeSide() = moveSide { 0f }

    private fun moveSide(to: () -> Float) {
        val compose = composeScope
        (compose ?: CoroutineScope(Dispatchers.Main)).launch { if (compose != null) side.animateTo(to(), spring(stiffness = Spring.StiffnessMediumLow)) else side.snapTo(0f) }
    }

    var pickingSideApp by mutableStateOf(false)

    internal var pages: Pages? = null

    internal var showPage: (Int) -> Unit = {}

    var pickingLiveApp by mutableStateOf<OwlKind?>(null)

    internal var adjusting by mutableStateOf<AdjustedApp?>(null)

    internal var asking by mutableStateOf<TileApp?>(null)

    internal var big by mutableStateOf<BigApp?>(null)
        private set

    internal val growth = Animatable(0f)

    internal fun grow(app: BigApp) {
        shrunk()
        big = app
        app.grows(true)
        moveBig(1f)
    }

    internal fun shrunk() {
        big?.grows?.invoke(false)
        big = null
    }

    fun shrink() = moveBig(0f)

    private fun moveBig(to: Float) {
        val grown = big ?: return
        val compose = composeScope
        (compose ?: CoroutineScope(Dispatchers.Main)).launch {
            if (compose != null) growth.animateTo(to, spring(stiffness = Spring.StiffnessMediumLow)) else growth.snapTo(to)
            if (to == 0f && big === grown) shrunk()
        }
    }

    val homeCovered: Boolean
        get() = drawer.value > 0.99f || side.value > 0.99f || growth.value > 0.99f || shared != null || sharing != null || pickingAppWidget

    internal val atHome: Boolean
        get() =
            drawer.value == 0f && side.value == 0f && pulled == null && big == null && !homeMenuOpen && shared == null && sharing == null && !pickingAppWidget && editing == null

    fun closeScreens() {
        homeMenuOpen = false
        shared = null
        sharing = null
        pickingAppWidget = false
        pickingSideApp = false
        adjusting = null
        asking = null
    }

    var editing by mutableStateOf<String?>(null)

    val homeEntry = FocusRequester()

    val stripEntry = FocusRequester()

    fun focusHome() = drawer.value == 0f && pulled == null && !homeMenuOpen && homeEntry.requestFocus()

    var wallpaperOffset by mutableFloatStateOf(0.5f)

    var barHeight by mutableIntStateOf(0)

    var faceShowing by mutableStateOf(false)

    var barShift by mutableStateOf<() -> Float>({ 0f })

    var homeMoving by mutableStateOf<() -> Boolean>({ false })

    var statusBarAway by mutableStateOf(false)

    val fullScreen: Boolean
        get() = statusBarAway && drawer.value < 0.01f && !homeMenuOpen && shared == null && sharing == null

    var currentPage by mutableIntStateOf(1)

    var query by mutableStateOf("")

    var promptRequest by mutableStateOf<PromptRequest?>(null)

    var requestedPage by mutableStateOf<Int?>(null)

    var onHomeAgain: () -> Unit = {}
    var onRemovalUndone: (page: Int) -> Unit = {}

    /** Compose animations need a composition's frame clock. */
    private var composeScope: CoroutineScope? = null
    private val scope get() = composeScope ?: CoroutineScope(Dispatchers.Main)

    @Composable
    fun bindScope() {
        val s = rememberCoroutineScope()
        SideEffect { composeScope = s }
    }

    private fun animate(
        target: Float,
        stiffness: Float,
    ) = composeScope?.launch { drawer.animateTo(target, spring(stiffness = stiffness)) }
        ?: scope.launch { drawer.snapTo(target) }

    fun open() = animate(1f, Spring.StiffnessMediumLow)

    fun close() = animate(0f, Spring.StiffnessMedium)

    /** Compose animations pause while the launcher is in the background, and could leave an invisible drawer catching touches. */
    fun closeNow() =
        scope.launch {
            drawer.snapTo(0f)
            side.snapTo(0f)
            if (big != null && growth.targetValue > 0.5f) {
                growth.snapTo(1f)
            } else {
                growth.snapTo(0f)
                shrunk()
            }
            if (pulled != null && pull.targetValue > 0.5f) {
                pull.snapTo(1f)
            } else {
                pull.snapTo(0f)
                pulled = null
            }
        }

    fun toggle() = if (drawer.targetValue > 0.5f) close() else open()

    private var lastDragUp = false

    fun dragBy(fraction: Float) = scope.launch {
        if (fraction != 0f) lastDragUp = fraction > 0
        drawer.snapTo((drawer.value + fraction).coerceIn(0f, 1f)) }

    val pull = Animatable(0f)

    var pulled by mutableStateOf<String?>(null)

    /** A finger lifting can turn a slow drag's last step the other way. */
    private var pullFromOpen = false

    fun startPull() {
        pullFromOpen = pull.targetValue > 0.5f
    }

    fun pullBy(fraction: Float) = scope.launch { pull.snapTo((pull.value + fraction).coerceIn(0f, 1f)) }

    fun settlePull(velocity: Float) {
        if (Reach.now.opens(pull.value, velocity, pullFromOpen, part = 0.2f)) composeScope?.launch { pull.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) } else closePull()
    }

    fun openPull(name: String) {
        val compose = composeScope ?: return
        close()
        pulled = name
        compose.launch { pull.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
    }

    fun closePull() {
        // Read once: composition can start between launching and running, and animating outside it has no frame clock.
        val compose = composeScope
        (compose ?: CoroutineScope(Dispatchers.Main)).launch {
            if (compose != null) pull.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) else pull.snapTo(0f)
            pulled = null
        }
    }

    fun settle(velocity: Float) {
        val reach = Reach.now
        when {
            velocity < -reach.flung -> open()
            velocity > reach.flung -> close()
            // Compose sometimes reports 0 velocity for the first gesture after resuming.
            velocity == 0f && drawer.value > 0.05f -> if (lastDragUp) open() else close()
            drawer.value > reach.drawer(lastDragUp) -> open()
            else -> close()
        }
    }
}

fun LauncherState.withAgent(
    runtime: Runtime,
    title: String,
    command: (bin: String) -> String,
) {
    val agent = runtime.agents.default ?: return show(SettingsPage.Agents)
    runtime.terminal(command(agent.bin), title, agent)
}
