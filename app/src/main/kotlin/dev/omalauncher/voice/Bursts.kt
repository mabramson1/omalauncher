package dev.omalauncher.voice

import kotlin.math.sqrt

internal class Bursts {
    private val frame = FloatArray(FRAME)
    private var filled = 0
    private val recent = FloatArray(RECENT)
    private val sorted = FloatArray(RECENT)
    private var kept = 0
    private var next = 0
    private var loud = 0
    private var speaking = false
    private var quiet = 0
    private var length = 0
    private var opened = false

    fun hears(
        samples: FloatArray,
        whole: Boolean,
    ): Int? {
        var part: Int? = null
        for ((i, v) in samples.withIndex()) {
            frame[filled++] = v
            if (filled < FRAME) continue
            filled = 0
            val said = frame(whole) ?: continue
            part = said + BEFORE + samples.size - 1 - i
        }
        return part
    }

    fun reset() {
        filled = 0
        kept = 0
        next = 0
        over()
    }

    private fun frame(whole: Boolean): Int? {
        var sum = 0f
        for (v in frame) sum += v * v
        val level = sqrt(sum / FRAME)
        val floor = floor(level)
        loud = (loud shl 1 or if (level > ONSET * floor && level > FAINTEST) 1 else 0) and LAST_FEW
        if (!speaking) {
            if (loud.countOneBits() < ENOUGH) return null
            speaking = true
            length = ONSET_FRAMES
            return null
        }
        length++
        quiet = if (level > REST * floor) 0 else quiet + 1
        if (quiet >= PAUSE) {
            val said = (length * FRAME).takeIf { length <= LONGEST && (whole || !opened) }
            over()
            return said
        }
        if (!opened && length >= OPENING) {
            opened = true
            return length * FRAME
        }
        if (length > ENDLESS) over()
        return null
    }

    private fun floor(level: Float): Float {
        recent[next] = level
        next = (next + 1) % RECENT
        if (kept < RECENT) kept++
        recent.copyInto(sorted, 0, 0, kept)
        sorted.sort(0, kept)
        return maxOf(sorted[(kept * FLOOR).toInt()], STILLEST)
    }

    private fun over() {
        loud = 0
        speaking = false
        quiet = 0
        length = 0
        opened = false
    }

    private companion object {
        const val RATE = 16_000
        const val FRAME = RATE / 50
        const val RECENT = 250
        const val FLOOR = 0.7f
        const val STILLEST = 0.0002f
        const val FAINTEST = 0.0008f
        const val ONSET = 2f
        const val REST = 1.6f
        const val LAST_FEW = 0b11111
        const val ENOUGH = 3
        const val ONSET_FRAMES = 5
        const val PAUSE = 13
        const val OPENING = 65
        const val LONGEST = 200
        const val ENDLESS = 300
        const val BEFORE = RATE * 3 / 10
    }
}
