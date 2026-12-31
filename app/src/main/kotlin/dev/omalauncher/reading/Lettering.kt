package dev.omalauncher.reading

import dev.omalauncher.linux.Pixels
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Word(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal class Spot(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width get() = right - left
    val height get() = bottom - top
}

internal object Lettering {
    const val LINE = 48

    fun finds(
        width: Int,
        height: Int,
    ): Pair<Int, Int> {
        val by = min(1f, LONGEST.toFloat() / max(width, height))
        return grid(width * by) to grid(height * by)
    }

    private fun grid(side: Float) = max(GRID, (side / GRID).roundToInt() * GRID)

    fun lineWidth(spot: Spot): Int = ceil(LINE * spot.width.toDouble() / spot.height).toInt().coerceIn(NARROWEST, WIDEST)

    fun planes(
        argb: IntArray,
        mean: FloatArray,
        spread: FloatArray,
        into: FloatArray = FloatArray(argb.size * 3),
        at: Int = 0,
        plane: Int = argb.size,
        row: Int = argb.size,
        stride: Int = argb.size,
    ): FloatArray {
        for (i in argb.indices) {
            val to = at + i / row * stride + i % row
            val c = argb[i]
            into[to] = ((c and 0xFF) / 255f - mean[0]) / spread[0]
            into[to + plane] = ((c shr 8 and 0xFF) / 255f - mean[1]) / spread[1]
            into[to + 2 * plane] = ((c shr 16 and 0xFF) / 255f - mean[2]) / spread[2]
        }
        return into
    }

    fun scaled(
        p: Pixels,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        toWidth: Int,
        toHeight: Int,
    ): IntArray {
        val out = IntArray(toWidth * toHeight)
        val xs = FloatArray(toWidth) { ((it + 0.5f) * width / toWidth - 0.5f).coerceIn(0f, width - 1f) }
        for (y in 0 until toHeight) {
            val sy = ((y + 0.5f) * height / toHeight - 0.5f).coerceIn(0f, height - 1f)
            val y0 = sy.toInt()
            val fy = sy - y0
            val upper = (top + y0) * p.width + left
            val lower = (top + min(y0 + 1, height - 1)) * p.width + left
            for (x in 0 until toWidth) {
                val x0 = xs[x].toInt()
                val fx = xs[x] - x0
                val x1 = min(x0 + 1, width - 1)
                val a = p.argb[upper + x0]
                val b = p.argb[upper + x1]
                val c = p.argb[lower + x0]
                val d = p.argb[lower + x1]

                fun mixed(shift: Int): Int {
                    val above = (a shr shift and 0xFF) * (1 - fx) + (b shr shift and 0xFF) * fx
                    val below = (c shr shift and 0xFF) * (1 - fx) + (d shr shift and 0xFF) * fx
                    return (above * (1 - fy) + below * fy + 0.5f).toInt()
                }
                out[y * toWidth + x] = (mixed(16) shl 16) or (mixed(8) shl 8) or mixed(0)
            }
        }
        return out
    }

    fun spots(
        map: FloatArray,
        width: Int,
        height: Int,
        toWidth: Int,
        toHeight: Int,
    ): List<Spot> {
        val seen = BooleanArray(width * height)
        val queue = IntArray(width * height)
        val sx = toWidth.toFloat() / width
        val sy = toHeight.toFloat() / height
        val out = ArrayList<Spot>()
        for (start in 0 until width * height) {
            if (seen[start] || map[start] <= WRITTEN) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var x0 = width
            var x1 = 0
            var y0 = height
            var y1 = 0
            var sum = 0.0

            fun reach(i: Int) {
                if (seen[i] || map[i] <= WRITTEN) return
                seen[i] = true
                queue[tail++] = i
            }
            while (head < tail) {
                val i = queue[head++]
                val x = i % width
                val y = i / width
                sum += map[i]
                x0 = min(x0, x)
                x1 = max(x1, x)
                y0 = min(y0, y)
                y1 = max(y1, y)
                if (x > 0) reach(i - 1)
                if (x < width - 1) reach(i + 1)
                if (y > 0) reach(i - width)
                if (y < height - 1) reach(i + width)
            }
            val w = x1 - x0 + 1
            val h = y1 - y0 + 1
            if (min(w, h) < THINNEST || sum / tail < SURE) continue
            val room = w * h * ROOM / (2f * (w + h))
            out +=
                Spot(
                    ((x0 - room) * sx).toInt().coerceIn(0, toWidth - 1),
                    ((y0 - room) * sy).toInt().coerceIn(0, toHeight - 1),
                    ((x1 + 1 + room) * sx).toInt().coerceIn(1, toWidth),
                    ((y1 + 1 + room) * sy).toInt().coerceIn(1, toHeight),
                )
            if (out.size >= MOST_SPOTS) break
        }
        return out.filter { it.width >= 2 && it.height >= 2 }
    }

    fun text(
        said: FloatArray,
        steps: Int,
        letters: List<String>,
        from: Int = 0,
    ): String {
        val classes = letters.size + 2
        val out = StringBuilder()
        var last = 0
        var sum = 0f
        var count = 0
        for (step in 0 until steps) {
            val at = from + step * classes
            var best = 0
            for (c in 1 until classes) if (said[at + c] > said[at + best]) best = c
            if (best != 0 && best != last) {
                out.append(letters.getOrElse(best - 1) { " " })
                sum += said[at + best]
                count++
            }
            last = best
        }
        return if (count == 0 || sum / count < READ) "" else out.toString().trim()
    }

    fun joined(words: List<Word>): List<Word> {
        val out = ArrayList<Word>()
        for (w in words.sortedBy { it.left }) {
            val beside =
                out.withIndex().filter { (_, o) ->
                    val high = max(o.bottom - o.top, w.bottom - w.top)
                    val low = min(o.bottom - o.top, w.bottom - w.top)
                    val shared = min(o.bottom, w.bottom) - max(o.top, w.top)
                    low >= high * ALIKE && shared >= low * ALIKE && w.left - o.right in -low..(low * GAP).toInt()
                }.maxByOrNull { it.value.right }
            if (beside == null) {
                out += w
            } else {
                val o = beside.value
                out[beside.index] = Word(o.text + " " + w.text, o.left, min(o.top, w.top), max(o.right, w.right), max(o.bottom, w.bottom))
            }
        }
        return out.sortedWith(compareBy({ (it.top + it.bottom) / 2 / ROW }, { it.left }))
    }

    private const val LONGEST = 1280
    private const val GRID = 32
    private const val NARROWEST = 8
    private const val WIDEST = 3200
    private const val WRITTEN = 0.2f
    private const val SURE = 0.45f
    private const val ROOM = 1.4f
    private const val THINNEST = 3
    private const val MOST_SPOTS = 300
    private const val READ = 0.6f
    private const val ALIKE = 0.7f
    private const val GAP = 0.5f
    private const val ROW = 24
}
