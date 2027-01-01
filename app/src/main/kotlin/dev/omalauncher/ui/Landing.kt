package dev.omalauncher.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.delay

class Landing(
    val title: String,
    val within: String? = null,
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    private var from: Long? = null

    var seen = false
        private set

    fun waits(): Boolean = !seen && now() - (from ?: now().also { from = it }) < OPEN_MS

    fun claim(): Boolean = waits().also { if (it) seen = true }

    private companion object {
        const val OPEN_MS = 5_000L
    }
}

val LocalLanding = compositionLocalOf<Landing?> { null }

@Composable
fun Modifier.landsOn(title: String): Modifier {
    val landing = LocalLanding.current?.takeIf { it.title == title } ?: return this
    return landed(landing, waitMs = 0)
}

@Composable
fun Modifier.landsAround(title: String): Modifier {
    val landing = LocalLanding.current?.takeIf { it.within == title } ?: return this
    return landed(landing, waitMs = ROW_MS)
}

@Composable
private fun Modifier.landed(
    landing: Landing,
    waitMs: Long,
): Modifier {
    val bring = remember(landing) { BringIntoViewRequester() }
    val glow = remember(landing) { Animatable(0f) }
    val placed = remember(landing) { arrayOf(Size.Zero) }
    val around = with(LocalDensity.current) { AROUND.toPx() }
    LaunchedEffect(landing) {
        delay(waitMs)
        withFrameNanos {}
        if (!landing.claim()) return@LaunchedEffect
        glow.snapTo(1f)
        bring.bringIntoView(Rect(0f, -around, placed[0].width, placed[0].height + around))
        delay(GLOW_MS)
        glow.animateTo(0f, tween(FADE_MS))
    }
    val color = Palette.accent
    return this
        .bringIntoViewRequester(bring)
        .onPlaced { placed[0] = it.size.toSize() }
        .drawWithContent {
            drawContent()
            if (glow.value == 0f) return@drawWithContent
            val edge = EDGE.toPx()
            val corner = 8.dp.toPx() * LauncherStyle.cornerScale
            drawRoundRect(color.copy(alpha = GLOW * glow.value), Offset(-edge, 0f), Size(size.width + 2 * edge, size.height), CornerRadius(corner))
        }
}

@Composable
fun SeekLanding(list: LazyListState) {
    val landing = LocalLanding.current ?: return
    LaunchedEffect(landing) {
        withFrameNanos {}
        while (landing.waits()) {
            val shown = list.layoutInfo
            val last = shown.visibleItemsInfo.lastOrNull()?.index ?: return@LaunchedEffect
            repeat(SETTLES) { withFrameNanos {} }
            if (!landing.waits()) return@LaunchedEffect
            if (last >= shown.totalItemsCount - 1) return@LaunchedEffect list.scrollToItem(0)
            list.scrollToItem(last)
        }
    }
}

private val AROUND = 140.dp
private val EDGE = 6.dp
private const val GLOW = 0.28f
private const val GLOW_MS = 900L
private const val FADE_MS = 900
private const val ROW_MS = 500L
private const val SETTLES = 3
