package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import java.util.Base64
import kotlin.math.abs
import kotlin.math.hypot

internal object Sight {
    class Found(
        val x: Float,
        val y: Float,
        val misfit: Float,
    )

    fun look(
        p: Pixels,
        x: Float,
        y: Float,
    ): String? {
        val side = side(p)
        val out = IntArray(CELLS)
        Sums(p).cells(x * p.width - side / 2f, y * p.height - side / 2f, side, out)
        if (plain(out)) return null
        return Base64.getEncoder().encodeToString(ByteArray(CELLS) { out[it].toByte() })
    }

    fun find(
        p: Pixels,
        look: String,
        x: Float,
        y: Float,
        everywhere: Boolean = true,
    ): Found? {
        val bytes = runCatching { Base64.getDecoder().decode(look) }.getOrNull()?.takeIf { it.size == CELLS } ?: return null
        val want = IntArray(CELLS) { bytes[it].toInt() and 0xff }
        val sums = Sums(p)
        val side = side(p)
        val fine = (side / GRID / 2).coerceAtLeast(1)
        val reach = ((side * NEAR).toInt() / fine * fine).toFloat()
        val left = x * p.width - side / 2f
        val top = y * p.height - side / 2f
        val near = best(sums, want, side, left - reach, top - reach, left + reach, top + reach, fine)
        if (near != null && near.misfit <= FITS) return near
        if (near != null && fine > 1) refined(sums, want, side, near, fine.toFloat())?.let { return it }
        if (!everywhere) return null
        val margin = side / 2f
        val coarse = best(sums, want, side, -margin, -margin, p.width - margin, p.height - margin, (side / GRID).coerceAtLeast(1)) ?: return null
        return refined(sums, want, side, coarse, (side / GRID).toFloat())?.takeIf { it.misfit <= FITS_AFAR }
    }

    private fun refined(
        sums: Sums,
        want: IntArray,
        side: Int,
        about: Found,
        reach: Float,
    ): Found? {
        val x = about.x * sums.width - side / 2f
        val y = about.y * sums.height - side / 2f
        return best(sums, want, side, x - reach, y - reach, x + reach, y + reach, 1)?.takeIf { it.misfit <= FITS }
    }

    fun side(p: Pixels): Int = (minOf(p.width, p.height) * PART).toInt().coerceAtLeast(GRID)

    private fun best(
        sums: Sums,
        want: IntArray,
        side: Int,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        step: Int,
    ): Found? {
        val cells = IntArray(CELLS)
        val midX = (left + right) / 2
        val midY = (top + bottom) / 2
        var least = Float.MAX_VALUE
        var bx = 0f
        var by = 0f
        var score = Float.MAX_VALUE
        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                sums.cells(x, y, side, cells)
                val misfit = misfit(want, cells)
                val far = misfit + hypot(x - midX, y - midY) / side * DISTANCE
                if (far < score) {
                    score = far
                    least = misfit
                    bx = x
                    by = y
                }
                x += step
            }
            y += step
        }
        return if (least == Float.MAX_VALUE) null else Found((bx + side / 2f) / sums.width, (by + side / 2f) / sums.height, least)
    }

    private fun misfit(
        a: IntArray,
        b: IntArray,
    ): Float {
        var worst = 0
        var block = 0
        while (block < BLOCKS * BLOCKS) {
            val r0 = block / BLOCKS * PER_BLOCK
            val c0 = block % BLOCKS * PER_BLOCK
            var sum = 0
            for (r in r0 until r0 + PER_BLOCK) {
                var i = (r * GRID + c0) * 3
                repeat(PER_BLOCK * 3) {
                    sum += abs(a[i] - b[i])
                    i++
                }
            }
            if (sum > worst) worst = sum
            block++
        }
        return worst.toFloat() / (PER_BLOCK * PER_BLOCK * 3)
    }

    private fun plain(cells: IntArray): Boolean {
        var spread = 0
        for (channel in 0 until 3) {
            var low = 255
            var high = 0
            for (i in channel until CELLS step 3) {
                low = minOf(low, cells[i])
                high = maxOf(high, cells[i])
            }
            spread = maxOf(spread, high - low)
        }
        return spread < PLAIN
    }

    private class Sums(
        p: Pixels,
    ) {
        val width = p.width
        val height = p.height
        private val row = width + 1
        private val red = IntArray(row * (height + 1))
        private val green = IntArray(row * (height + 1))
        private val blue = IntArray(row * (height + 1))

        init {
            for (y in 0 until height) {
                var r = 0
                var g = 0
                var b = 0
                for (x in 0 until width) {
                    val v = p.argb[y * width + x]
                    r += v shr 16 and 0xff
                    g += v shr 8 and 0xff
                    b += v and 0xff
                    val at = (y + 1) * row + x + 1
                    red[at] = red[at - row] + r
                    green[at] = green[at - row] + g
                    blue[at] = blue[at - row] + b
                }
            }
        }

        fun cells(
            left: Float,
            top: Float,
            side: Int,
            out: IntArray,
        ) {
            var o = 0
            for (r in 0 until GRID) {
                val y0 = (top + side * r / GRID.toFloat()).toInt().coerceIn(0, height - 1)
                val y1 = (top + side * (r + 1) / GRID.toFloat()).toInt().coerceIn(y0 + 1, height)
                for (c in 0 until GRID) {
                    val x0 = (left + side * c / GRID.toFloat()).toInt().coerceIn(0, width - 1)
                    val x1 = (left + side * (c + 1) / GRID.toFloat()).toInt().coerceIn(x0 + 1, width)
                    val n = (x1 - x0) * (y1 - y0)
                    val a = y0 * row + x0
                    val b = y0 * row + x1
                    val d = y1 * row + x0
                    val e = y1 * row + x1
                    out[o++] = (red[e] - red[b] - red[d] + red[a]) / n
                    out[o++] = (green[e] - green[b] - green[d] + green[a]) / n
                    out[o++] = (blue[e] - blue[b] - blue[d] + blue[a]) / n
                }
            }
        }
    }

    private const val GRID = 12
    private const val CELLS = GRID * GRID * 3
    private const val BLOCKS = 3
    private const val PER_BLOCK = GRID / BLOCKS
    private const val PART = 0.16f
    private const val NEAR = 0.6f
    private const val DISTANCE = 1.5f
    private const val FITS = 24f
    private const val FITS_AFAR = 16f
    private const val PLAIN = 40
}
