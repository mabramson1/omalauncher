package dev.omalauncher.page

import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class Trim(
    val top: Double = 0.0,
    val right: Double = 0.0,
    val bottom: Double = 0.0,
    val left: Double = 0.0,
) {
    fun within(): Trim {
        val (t, b) = pair(top, bottom)
        val (l, r) = pair(left, right)
        return Trim(t, r, b, l)
    }

    fun whole(
        width: Int,
        height: Int,
    ): Pair<Int, Int> = (width / (1 - left - right)).roundToInt() to (height / (1 - top - bottom)).roundToInt()

    fun hidden(
        width: Int,
        height: Int,
    ): Pair<Int, Int> = (width * left).roundToInt() to (height * top).roundToInt()

    fun above(height: Int): Int = whole(0, height).let { (width, all) -> hidden(width, all).second }

    private fun pair(
        a: Double,
        b: Double,
    ): Pair<Double, Double> {
        val x = if (a.isFinite()) a.coerceIn(0.0, MOST) else 0.0
        val y = if (b.isFinite()) b.coerceIn(0.0, MOST) else 0.0
        val over = (x + y) / MOST
        return if (over > 1) x / over to y / over else x to y
    }

    companion object {
        const val MOST = 0.7
    }
}

internal fun shrunk(
    width: Int,
    height: Int,
    most: Int,
): Float = minOf(1f, sqrt(most.toDouble() / (width.toDouble() * height)).toFloat())

internal fun lookMatrix(
    look: String?,
    background: Int,
    foreground: Int,
    strength: Double = 1.0,
): FloatArray? {
    val (from, to) =
        when (look) {
            "gray" -> BLACK to WHITE
            "theme" -> background to foreground
            "inverted" -> foreground to background
            else -> return null
        }
    val matrix = FloatArray(20)
    val kept = (1 - strength.coerceIn(0.0, 1.0)).toFloat()
    for ((row, shift) in listOf(16, 8, 0).withIndex()) {
        val least = (from shr shift and 0xFF).toFloat()
        val span = ((to shr shift and 0xFF) - least) / 255f
        for ((column, weight) in LUMINANCE.withIndex()) matrix[row * 5 + column] = span * weight
        matrix[row * 5 + 4] = least
    }
    if (kept > 0f) {
        for (i in 0 until 15) matrix[i] *= 1 - kept
        for (row in 0..2) matrix[row * 6] += kept
    }
    matrix[18] = 1f
    return matrix
}

private const val BLACK = 0
private const val WHITE = 0xFFFFFF
private val LUMINANCE = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
