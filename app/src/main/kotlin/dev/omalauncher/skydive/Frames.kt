package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenView
import kotlin.math.abs

internal object Frames {
    class Moment(
        val pixels: Pixels,
        val at: Long,
    )

    class Tag(
        val text: String,
        val x: Float,
        val y: Float,
    )

    data class Box(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
    )

    class Layout(
        val width: Int,
        val height: Int,
        val older: List<Box>,
    )

    fun layout(
        width: Int,
        height: Int,
        older: Int,
    ): Layout {
        if (older == 0) return Layout(width, height, emptyList())
        if (width > height) {
            val w = (width - GAP) / 2
            val h = height * w / width
            return Layout(width, height + GAP + h, List(older.coerceAtMost(2)) { Box(it * (w + GAP), height + GAP, w, h) })
        }
        val h = (height - GAP) / 2
        val w = width * h / height
        return Layout(width + GAP + w, height, List(older.coerceAtMost(2)) { Box(width + GAP, it * (h + GAP), w, h) })
    }

    fun tags(
        view: ScreenView,
        width: Int,
        height: Int,
        size: Float,
    ): List<Tag> {
        if (view.width <= 0 || view.height <= 0) return emptyList()
        val out = ArrayList<Tag>()
        for ((i, n) in view.nodes.withIndex()) {
            if (!n.click && !n.edit && n.checked == null && n.range == null) continue
            val left = n.bounds[0].toFloat() * width / view.width
            val top = n.bounds[1].toFloat() * height / view.height
            val wide = n.bounds[2].toFloat() * width / view.width - left
            val high = n.bounds[3].toFloat() * height / view.height - top
            if (wide < size / 2 || high < size / 2 || wide * high > width * height * MOST || left >= width || top >= height) continue
            val text = view.ids[i].toString()
            val room = tagWidth(text, size)
            var x = left.coerceIn(0f, width - room)
            val y = top.coerceIn(0f, height - size)
            var tries = 0
            while (out.any { abs(it.y - y) < size && x < it.x + tagWidth(it.text, size) && it.x < x + room } && tries++ < MAX_SHIFTS) x += room
            if (tries > MAX_SHIFTS || x + room > width) continue
            out += Tag(text, x, y)
            if (out.size >= MAX_TAGS) break
        }
        return out
    }

    fun tagWidth(
        text: String,
        size: Float,
    ): Float = size * (text.length * LETTER + 0.4f)

    fun glimpse(p: Pixels): IntArray =
        IntArray(SIDE * SIDE) { i ->
            val x0 = i % SIDE * p.width / SIDE
            val y0 = i / SIDE * p.height / SIDE
            val x1 = (i % SIDE + 1) * p.width / SIDE
            val y1 = (i / SIDE + 1) * p.height / SIDE
            var sum = 0L
            var n = 0
            for (y in y0 until y1 step SKIP) {
                for (x in x0 until x1 step SKIP) {
                    val v = p.argb[y * p.width + x]
                    sum += ((v shr 16 and 0xff) * 3 + (v shr 8 and 0xff) * 6 + (v and 0xff)) / 10
                    n++
                }
            }
            (sum / n.coerceAtLeast(1)).toInt()
        }

    fun changed(
        a: IntArray,
        b: IntArray,
    ): Int = a.indices.count { abs(a[it] - b[it]) > STEP } * 100 / a.size

    const val GAP = 6
    private const val MOST = 0.5f
    private const val LETTER = 0.62f
    private const val MAX_TAGS = 40
    private const val MAX_SHIFTS = 3
    private const val SIDE = 24
    private const val SKIP = 3
    private const val STEP = 24
}
