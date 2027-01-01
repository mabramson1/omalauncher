package dev.omalauncher.ui.home

import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.LauncherStyle
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.widgets.AppWidgetItem
import dev.omalauncher.widgets.HomeItem
import dev.omalauncher.widgets.StackItem
import dev.omalauncher.widgets.Stacks
import dev.omalauncher.widgets.WidgetItem

@Composable
internal fun StackTile(
    item: StackItem,
    modifier: Modifier,
    onShow: (Int) -> Unit,
    member: @Composable (HomeItem, Modifier) -> Unit,
) {
    val next = stringResource(R.string.home_stack_next)
    val size = item.members.size
    var turned by remember(item.key, item.shown) { mutableIntStateOf(0) }
    val showing = (item.shown + turned).mod(size)
    val current by rememberUpdatedState(showing)
    val rotate = LauncherStyle.style[Style.STACK_ROTATE]
    if (rotate > 0 && !item.led) {
        LaunchedEffect(item.key, item.shown, turned, rotate) {
            delay(rotate * 1000L)
            turned++
        }
    }
    val swipe = with(LocalDensity.current) { SWIPE.toPx() }
    var dragged by remember { mutableFloatStateOf(0f) }
    val show by rememberUpdatedState(onShow)

    fun turn() {
        if (abs(dragged) > swipe) show((current + if (dragged < 0) 1 else -1).mod(size))
        dragged = 0f
    }
    val pulls = remember(item.key, size, swipe) { Pulls({ dragged += it }, ::turn) }
    Box(
        modifier.nestedScroll(pulls).pointerInput(item.key, size) {
            detectVerticalDragGestures(
                onDragStart = { dragged = 0f },
                onDragEnd = ::turn,
                onDragCancel = { dragged = 0f },
            ) { change, amount ->
                change.consume()
                dragged += amount
            }
        },
    ) {
        AnimatedContent(
            targetState = item.members[showing],
            transitionSpec = {
                val up = dragged <= 0f
                (fadeIn(tween(260)) + slideInVertically(tween(260)) { h -> if (up) h / 6 else -h / 6 }) togetherWith
                    (fadeOut(tween(180)) + slideOutVertically(tween(180)) { h -> if (up) -h / 6 else h / 6 })
            },
            contentKey = { it.key },
            label = "stack",
        ) { top -> member(top, Modifier.fillMaxSize()) }
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .clip(CircleShape)
                .clickable { onShow((showing + 1) % size) }
                .semantics { contentDescription = next }
                .padding(horizontal = 3.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item.members.indices.forEach { i ->
                val on = i == showing
                Box(
                    Modifier
                        .size(if (on) 6.dp else 4.dp)
                        .clip(CircleShape)
                        .background(if (on) Palette.accent else Palette.muted.copy(alpha = 0.6f)),
                )
            }
        }
    }
}

internal class Pulls(
    private val pulled: (Float) -> Unit,
    private val released: () -> Unit,
) : NestedScrollConnection {
    private var scrolled = false

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.y != 0f) scrolled = true
        if (scrolled) return Offset.Zero
        pulled(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!scrolled) released()
        scrolled = false
        return Velocity.Zero
    }
}

private val SWIPE = 36.dp

@Composable
internal fun StackChooser(
    runtime: Runtime,
    item: HomeItem,
    onDismiss: () -> Unit,
    onPick: (HomeItem) -> Unit,
) {
    val engine = runtime.widgets
    val others = engine.itemsOn(item.page).filter { it.key != item.key && Stacks.stackable(it) }
    val pm = LocalContext.current.packageManager
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.home_stack_with), style = Mono.copy(fontSize = TextSize.Title))
        if (others.isEmpty()) BasicText(stringResource(R.string.home_stack_none), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(others, key = { it.key }) { other ->
                Column(Modifier.fillMaxWidth().clickable { onPick(other) }.padding(vertical = 10.dp)) {
                    BasicText(stackLabel(runtime, other, pm), style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
                }
            }
        }
    }
}

internal fun stackLabel(
    runtime: Runtime,
    item: HomeItem,
    pm: PackageManager,
): String =
    when (item) {
        is WidgetItem -> item.spec.name
        is AppWidgetItem -> runtime.widgets.appWidgets.info(item.id)?.loadLabel(pm) ?: item.provider.packageName
        is StackItem -> item.members.joinToString(" · ") { stackLabel(runtime, it, pm) }
        else -> item.key
    }
