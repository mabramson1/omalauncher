package dev.omalauncher.ui.home

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.withFrameNanos
import dev.omalauncher.speed.FrameTally
import dev.omalauncher.speed.SpeedCheck
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToLong

internal suspend fun LauncherState.swipesForSpeed(window: Window): SpeedCheck.HomeFrames {
    closeScreens()
    delay(SETTLES_MS)
    val pages = pages
    val width = window.decorView.width.toFloat()
    val turned =
        if (pages == null) {
            null
        } else {
            window.framesOf {
                repeat(TURNS) { turn ->
                    val way = if (turn / 2 % 2 == 0) -1 else 1
                    repeat(STEPS) {
                        withFrameNanos {}
                        pages.by(way * width / STEPS / 2)
                    }
                    pages.settle(way * FLING)
                    delay(AFTER_TURN_MS)
                }
            }
        }
    val drawn =
        window.framesOf {
            repeat(OPENINGS) {
                open()
                delay(AFTER_TURN_MS)
                close()
                delay(AFTER_TURN_MS)
            }
        }
    return SpeedCheck.HomeFrames(turned, drawn)
}

private suspend fun Window.framesOf(work: suspend () -> Unit): FrameTally.Sum? {
    val tally = FrameTally()
    val thread = HandlerThread("speed").apply { start() }
    @Suppress("DEPRECATION")
    val frame = (1e9 / windowManager.defaultDisplay.refreshRate).roundToLong()
    val listener =
        Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val due = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) metrics.getMetric(FrameMetrics.DEADLINE) else frame
            tally.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION), due)
        }
    addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
    try {
        withTimeoutOrNull(LONGEST_MS) { work() }
    } finally {
        removeOnFrameMetricsAvailableListener(listener)
        thread.quitSafely()
    }
    return tally.sum()
}

private const val SETTLES_MS = 1_500L
private const val LONGEST_MS = 15_000L
private const val TURNS = 8
private const val STEPS = 12
private const val FLING = 2_000f
private const val AFTER_TURN_MS = 700L
private const val OPENINGS = 4
