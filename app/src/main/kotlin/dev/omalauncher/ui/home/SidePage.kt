package dev.omalauncher.ui.home

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.Runtime
import dev.omalauncher.apps.AppHit
import dev.omalauncher.apps.appOf
import dev.omalauncher.apps.open
import dev.omalauncher.page.LiveApps
import dev.omalauncher.page.LiveScreen
import dev.omalauncher.page.PageTouch
import dev.omalauncher.page.PageTouch.Goes
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import kotlin.math.abs

internal const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

internal fun sideOpens(
    progress: Float,
    velocity: Float,
    fromOpen: Boolean,
): Boolean =
    when {
        velocity > FLUNG -> true
        velocity < -FLUNG -> false
        else -> progress > if (fromOpen) 0.7f else 0.3f
    }

internal const val FLUNG = 800f

internal class SideSwipe(
    private val atFirstPage: () -> Boolean,
    private val takes: () -> Takes,
    private val actsAt: Float,
    private val began: () -> Unit,
    private val moved: (Float) -> Unit,
    private val let: (Float) -> Unit,
) : NestedScrollConnection {
    sealed interface Takes {
        data object Nothing : Takes

        data object Page : Takes

        class Action(
            val run: () -> Unit,
        ) : Takes
    }

    private enum class Drag { New, AtTheEdge, Elsewhere, Page, Action, Acted }

    private var drag = Drag.New
    private var pulled = 0f
    private var action: () -> Unit = {}

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        start()
        return if (take(available.x)) Offset(available.x, 0f) else Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        start()
        if (drag != Drag.AtTheEdge) return Offset.Zero
        if (consumed.x != 0f) {
            drag = Drag.Elsewhere
            return Offset.Zero
        }
        if (available.x <= 0f) return Offset.Zero
        when (val it = takes()) {
            Takes.Nothing -> drag = Drag.Elsewhere
            Takes.Page -> {
                drag = Drag.Page
                began()
            }
            is Takes.Action -> {
                drag = Drag.Action
                pulled = 0f
                action = it.run
            }
        }
        return if (take(available.x)) Offset(available.x, 0f) else Offset.Zero
    }

    private fun start() {
        if (drag == Drag.New) drag = if (atFirstPage()) Drag.AtTheEdge else Drag.Elsewhere
    }

    private fun take(x: Float): Boolean {
        when (drag) {
            Drag.Page -> moved(x)
            Drag.Action -> {
                pulled += x
                if (pulled >= actsAt) {
                    drag = Drag.Acted
                    action()
                }
            }
            Drag.Acted -> {}
            else -> return false
        }
        return true
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val was = drag
        drag = Drag.New
        if (was == Drag.Page) let(available.x)
        return if (was == Drag.Page || was == Drag.Action || was == Drag.Acted) Velocity(available.x, 0f) else Velocity.Zero
    }
}

internal fun Runtime.sideApp(): AppHit? =
    when (val action = GestureAction.parse(gestures.swipeRight)) {
        is GestureAction.App -> findApp(action.app)?.let(AppHit::Android)
        is GestureAction.Listed -> appOf(this, action.key)
        else -> null
    }

internal fun Runtime.swipesRight(): Boolean =
    when (GestureAction.parse(gestures.swipeRight)) {
        GestureAction.Nothing -> false
        is GestureAction.App, is GestureAction.Listed -> !androidApps.listed || sideApp() != null
        else -> true
    }

@Composable
internal fun Modifier.sideSwipe(
    runtime: Runtime,
    state: LauncherState,
    pager: PagerState,
    enabled: Boolean,
): Modifier {
    val view = LocalView.current
    val actsAt = with(LocalDensity.current) { ActionDrag.toPx() }
    val allowed by rememberUpdatedState(enabled)
    val swipe =
        remember(runtime, state, pager, actsAt) {
            SideSwipe(
                atFirstPage = { allowed && pager.currentPage == 0 && abs(pager.currentPageOffsetFraction) < 0.001f },
                takes = {
                    when {
                        runtime.sideApp() != null -> SideSwipe.Takes.Page
                        !runtime.swipesRight() -> SideSwipe.Takes.Nothing
                        else -> runtime.gestureAction(runtime.gestures.swipeRight, state)?.let(SideSwipe.Takes::Action) ?: SideSwipe.Takes.Nothing
                    }
                },
                actsAt = actsAt,
                began = state::startSide,
                moved = { state.sideBy(it / view.width.coerceAtLeast(1)) },
                let = state::settleSide,
            )
        }
    return nestedScroll(swipe)
}

internal fun Modifier.pushedBySide(state: LauncherState): Modifier = graphicsLayer { translationX = state.side.value * size.width }

@Composable
internal fun SidePage(
    runtime: Runtime,
    state: LauncherState,
) {
    val app = runtime.sideApp() ?: return
    val out by remember(state) { derivedStateOf { state.side.value > 0f } }
    val component = (app as? AppHit.Android)?.app?.component
    val apps = runtime.liveApps()?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && it.ready && app.runsLive }
    val screen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && apps != null && component != null) sideScreen(apps, component.packageName).takeIf { it.refused != component } else null
    BackHandler(enabled = out) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && screen != null && !screen.covered) screen.back() else state.closeSide()
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && apps != null && screen != null && component != null) KeepsLive(apps, screen, component, out) { state.closeSide() }
    LaunchedEffect(app.key, screen == null) {
        if (screen != null) return@LaunchedEffect
        while (true) {
            snapshotFlow { state.side.value >= 1f }.first { it }
            if (app is AppHit.Android) runtime.openFaded(app) else app.open(runtime)
            delay(OPENS_MS)
            state.closeSide()
            snapshotFlow { state.side.value < 1f }.first { it }
        }
    }
    Column(
        Modifier
            .placedWhile { out }
            .fillMaxSize()
            .graphicsLayer { translationX = (state.side.value - 1f) * size.width }
            .background(Palette.background)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = null, indication = null) {}
            .safePadding(),
    ) {
        Box(Modifier.weight(1f)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && screen != null) SideLive(screen, state, leavesAnywhere = component?.packageName == GOOGLE_APP)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || screen == null || screen.covered) LastLook(runtime, app, component?.packageName)
        }
        if (screen != null) LeaveStrip(Modifier.movesSide(state))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun sideScreen(
    apps: LiveApps,
    pkg: String,
): LiveScreen {
    val screen = remember(apps) { apps.screen(pkg, keyboardInside = true) }
    DisposableEffect(screen) { onDispose { apps.done(screen) } }
    return screen
}

@Composable
private fun Modifier.movesSide(state: LauncherState): Modifier {
    val view = LocalView.current
    return draggable(
        orientation = Orientation.Horizontal,
        state = rememberDraggableState { dx -> state.sideBy(dx / view.width.coerceAtLeast(1)) },
        onDragStarted = { state.startSide() },
        onDragStopped = { velocity -> state.settleSide(velocity) },
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun SideLive(
    screen: LiveScreen,
    state: LauncherState,
    leavesAnywhere: Boolean,
) = AndroidView(
    factory = { SideView(it, screen, state) },
    modifier = Modifier.fillMaxSize(),
    update = { it.leavesAnywhere(leavesAnywhere) },
)

@SuppressLint("ViewConstructor")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class SideView(
    context: Context,
    screen: LiveScreen,
    private val state: LauncherState,
) : LiveView(context, screen) {
    private val touch = PageTouch(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
    private var speed: VelocityTracker? = null
    private var lastX = 0f

    fun leavesAnywhere(yes: Boolean) {
        touch.anywhere = yes
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val goes =
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    speed?.recycle()
                    speed = VelocityTracker.obtain()
                    lastX = event.rawX
                    touch.down(event.x, event.y)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    touch.anotherFinger()
                    touch.move(event.x, event.y)
                }
                else -> touch.move(event.x, event.y)
            }
        follow(event)
        when (goes) {
            Goes.App -> forward(event)
            Goes.TakenFromApp -> {
                forward(event, MotionEvent.ACTION_CANCEL)
                state.startSide()
            }
            Goes.Page -> {}
        }
        if (goes != Goes.App) state.sideBy((event.rawX - lastX) / width.coerceAtLeast(1))
        lastX = event.rawX
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (goes != Goes.App) {
                speed?.computeCurrentVelocity(1000)
                state.settleSide(speed?.xVelocity ?: 0f)
            }
            speed?.recycle()
            speed = null
        }
        return true
    }

    private fun follow(event: MotionEvent) {
        val raw = MotionEvent.obtain(event)
        raw.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        speed?.addMovement(raw)
        raw.recycle()
    }
}

private const val OPENS_MS = 2_500L
