package dev.omalauncher.ui

import kotlin.math.abs

internal enum class Rate { Free, High, Sixty }

internal class Mode(
    val id: Int,
    val width: Int,
    val height: Int,
    val hertz: Float,
)

internal fun rateFor(
    choice: String,
    saver: Boolean,
): Rate =
    when {
        choice == "60" -> Rate.Sixty
        saver -> Rate.Free
        choice == "max" -> Rate.High
        else -> Rate.Free
    }

internal fun modeFor(
    rate: Rate,
    modes: List<Mode>,
    current: Int,
): Int {
    if (rate == Rate.Free) return 0
    val now = modes.firstOrNull { it.id == current } ?: return 0
    val same = modes.filter { it.width == now.width && it.height == now.height }
    return (if (rate == Rate.High) same.maxBy { it.hertz } else same.minBy { abs(it.hertz - SIXTY) }).id
}

internal fun motionScale(
    system: Float,
    choice: String,
): Float =
    system *
        when (choice) {
            "off" -> 0f
            "fast" -> 0.6f
            "slow" -> 1.6f
            else -> 1f
        }

private const val SIXTY = 60f
