package dev.omalauncher.skydive

import kotlin.math.roundToInt

internal object Spot {
    const val ASKS = "it came to something to ask the user about first: "

    fun place(text: String): Pair<Float, Float>? {
        val parts = text.trim().split(Regex("[\\s,]+"))
        if (parts.size != 2 || parts.any { !PERCENT.matches(it) }) return null
        val (x, y) = parts.map { it.dropLast(1).toFloat() / 100 }
        return (x to y).takeIf { x <= 1f && y <= 1f }
    }

    fun percent(part: Float): String = "${(part * 1000).roundToInt() / 10f}%"

    fun scaled(step: List<String>): List<String> {
        val points =
            when (step.firstOrNull()) {
                "tap", "hold" -> if (step.size == 3) 2 else 0
                "swipe", "drag" -> if (step.size >= 5) 4 else 0
                else -> 0
            }
        val at = step.drop(1).take(points)
        if (points == 0 || at.any { (it.takeIf(BARE::matches)?.toFloat() ?: return step) > THOUSAND }) return step
        return step.take(1) + at.map { percent(it.toFloat() / THOUSAND) } + step.drop(1 + points)
    }

    fun shown(step: List<String>): List<String> =
        if (step.firstOrNull() !in setOf("tap", "hold", "swipe", "drag")) step else step.map { w -> if (PERCENT.matches(w)) (w.dropLast(1).toFloat() * 10).roundToInt().toString() else w }

    private const val THOUSAND = 1000f
    private val BARE = Regex("\\d+(\\.\\d+)?")
    private val PERCENT = Regex("\\d{1,3}(\\.\\d+)?%")
}
