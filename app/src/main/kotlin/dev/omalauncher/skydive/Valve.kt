package dev.omalauncher.skydive

import kotlin.math.sqrt

internal class Valve(
    rate: Int,
) {
    class Out(
        val pieces: List<ByteArray>,
        val closes: Boolean,
    )

    private val second = rate * 2
    private val before = ArrayDeque<ByteArray>()
    private var kept = 0
    private var quiet = 0
    private var floor = 0.0

    @Volatile var open = true
        private set

    fun through(
        piece: ByteArray,
        speaking: Boolean?,
    ): Out {
        val loud = loud(piece)
        if (speaking == null || speaking || loud) {
            quiet = 0
            val all = before.toList() + piece
            before.clear()
            kept = 0
            open = true
            return Out(all, closes = false)
        }
        quiet += piece.size
        if (open && quiet < second * TAIL_S) return Out(listOf(piece), closes = false)
        val closes = open
        open = false
        before += piece
        kept += piece.size
        while (kept - before.first().size > second * BEFORE_S) kept -= before.removeFirst().size
        return Out(emptyList(), closes)
    }

    private fun loud(piece: ByteArray): Boolean {
        val n = piece.size / 2
        if (n == 0) return false
        var sum = 0.0
        for (i in 0 until n) {
            val v = ((piece[2 * i + 1].toInt() shl 8) or (piece[2 * i].toInt() and 0xff)).toDouble()
            sum += v * v
        }
        val now = sqrt(sum / n)
        floor = if (floor == 0.0 || now < floor) now else floor + (now - floor) * RISES
        return now > LEAST && now > floor * OVER
    }

    private companion object {
        const val TAIL_S = 4
        const val BEFORE_S = 1
        const val RISES = 0.02
        const val LEAST = 260.0
        const val OVER = 2.2
    }
}
