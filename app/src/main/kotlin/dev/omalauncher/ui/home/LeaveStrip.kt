package dev.omalauncher.ui.home

import dev.omalauncher.ui.HomeGap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import dev.omalauncher.widgets.render.LocalLongPressClaim
import dev.omalauncher.widgets.render.TileApp
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Style
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

internal class Leaves(
    val strip: Modifier,
    val adjusts: (TileApp) -> Unit,
    val grows: (TileApp) -> Unit,
    val now: () -> Unit,
)

internal val LocalLeaves = compositionLocalOf<Leaves?> { null }

@Composable
internal fun LeaveStrip(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(LauncherStyle.style[Style.EDGE_STRIP].dp).background(Palette.background), contentAlignment = Alignment.Center) {
        Box(Modifier.size(96.dp, 4.dp).background(Palette.muted.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
    }
}

@Composable
internal fun Modifier.held(
    twice: () -> Unit,
    run: () -> Unit,
): Modifier {
    val claim = LocalLongPressClaim.current
    val haptics = LocalHapticFeedback.current
    val held by rememberUpdatedState(run)
    val tapped by rememberUpdatedState(twice)
    return pointerInput(claim) {
        detectTapGestures(
            onDoubleTap = { tapped() },
            onLongPress = {
                claim?.claim()
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                held()
            },
        )
    }
}

internal class Pages(
    val by: (Float) -> Unit,
    val settle: (Float) -> Unit,
)

internal fun pageAfter(
    at: Float,
    velocity: Float,
    pages: Int,
): Int {
    val page =
        when {
            velocity < -Reach.now.flung -> ceil(at)
            velocity > Reach.now.flung -> floor(at)
            else -> round(at)
        }
    return page.toInt().coerceIn(0, (pages - 1).coerceAtLeast(0))
}

internal fun Modifier.leavesBox(
    terminals: TerminalTiles,
    state: LauncherState,
): Modifier =
    pointerInput(terminals, state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!terminals.usingApp) return@awaitEachGesture
            terminals.deactivate()
            val speed = VelocityTracker()
            var paging = false
            while (true) {
                val finger = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                speed.addPosition(finger.uptimeMillis, finger.position)
                val moved = finger.position - down.position
                if (!paging && abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) >= abs(moved.x)) return@awaitEachGesture
                paging = paging || abs(moved.x) > viewConfiguration.touchSlop
                if (paging) {
                    finger.consume()
                    state.pages?.by?.invoke(finger.position.x - finger.previousPosition.x)
                }
                if (!finger.pressed) break
            }
            if (paging) state.pages?.settle?.invoke(speed.calculateVelocity().x)
        }
    }

internal fun Modifier.leaveHandle(shown: () -> Boolean): Modifier =
    drawWithContent {
        drawContent()
        if (!shown()) return@drawWithContent
        val bar = Size(96.dp.toPx(), 4.dp.toPx())
        drawRoundRect(Palette.muted, Offset((size.width - bar.width) / 2, -(HomeGap.toPx() + bar.height) / 2), bar, CornerRadius(bar.height / 2))
    }

@Composable
internal fun Modifier.sidewaysLeaves(leave: () -> Unit): Modifier {
    val enough = with(LocalDensity.current) { Reach.now.action.toPx() }
    var moved by remember { mutableFloatStateOf(0f) }
    return draggable(
        orientation = Orientation.Horizontal,
        state = rememberDraggableState { moved += it },
        onDragStarted = { moved = 0f },
        onDragStopped = { velocity -> if (abs(moved) >= enough || abs(velocity) > Reach.now.flung) leave() },
    )
}
