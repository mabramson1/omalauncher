package dev.omalauncher.voice

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

internal class VoicePrint(
    val takes: List<Array<FloatArray>>,
    val heardAs: List<String> = emptyList(),
    val voice: FloatArray? = null,
) {
    val spread: Float = takes.indices.map { i -> takes.filterIndexed { j, _ -> j != i }.map { apart(takes[i], it) }.sorted().take(NEAREST).average().toFloat() }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }

    val close: Float = (spread + LOOSER).coerceIn(CLOSE_LEAST, CLOSE_MOST)

    val sure: Float = minOf(spread + STRICTER, SURE_MOST)

    val alone: Float = minOf(spread + STRICTER * 2, ALONE_MOST)

    fun save(to: File) {
        to.parentFile?.mkdirs()
        val next = File(to.path + ".new")
        DataOutputStream(next.outputStream().buffered()).use { out ->
            out.writeInt(VERSION)
            out.writeInt(takes.size)
            for (take in takes) {
                out.writeInt(take.size)
                for (frame in take) for (v in frame) out.writeFloat(v)
            }
            out.writeInt(heardAs.size)
            heardAs.forEach(out::writeUTF)
            out.writeInt(voice?.size ?: 0)
            voice?.forEach(out::writeFloat)
        }
        check(next.renameTo(to)) { "can't save ${to.name}" }
    }

    class Matcher(
        private val print: VoicePrint,
        private val checked: Boolean = true,
    ) {
        enum class Match { Sure, Close }

        private val sound = Sound()

        private val span = maxOf(SPAN, print.takes.maxOf { it.size } + SPAN_OVER)

        fun hears(samples: FloatArray): Match? {
            sound.add(samples)
            val nearest = nearest() ?: return null
            return if (nearest <= if (checked) print.sure else print.alone) Match.Sure else if (nearest <= print.close) Match.Close else null
        }

        fun nearest(): Float? {
            val now = sound.features(span) ?: return null
            return print.takes.map { ends(it, now) }.sorted().take(NEAREST).average().toFloat()
        }

        fun reset() = sound.clear()
    }

    class Sound {
        private val rest = FloatArray(WINDOW)
        private var filled = 0
        private val frames = ArrayDeque<FloatArray>()
        private val floor = FloatArray(MELS)
        private var since = 0

        fun clear() {
            frames.clear()
            filled = 0
        }

        fun add(samples: FloatArray) {
            var at = 0
            while (at < samples.size) {
                val n = minOf(WINDOW - filled, samples.size - at)
                samples.copyInto(rest, filled, at, at + n)
                filled += n
                at += n
                if (filled < WINDOW) break
                frames.addLast(mels(rest))
                while (frames.size > KEPT) frames.removeFirst()
                rest.copyInto(rest, 0, HOP, WINDOW)
                filled = WINDOW - HOP
                if (since-- <= 0 && (frames.size >= FLOOR_LEAST || floor[0] == 0f)) {
                    listen()
                    since = FLOOR_EVERY
                }
            }
        }

        private fun listen() {
            val column = FloatArray(frames.size)
            for (m in 0 until MELS) {
                for (i in column.indices) column[i] = frames[i][m]
                column.sort()
                floor[m] = column[column.size * FLOOR_PART / 100] * FLOOR_OVER
            }
        }

        fun features(span: Int): Array<FloatArray>? {
            if (frames.size < SPEECH_LEAST) return null
            val from = maxOf(0, frames.size - span)
            val (cepstra, loud) = cepstra(from, frames.size)
            return if (loud.count { it } < LOUD_LEAST) null else level(cepstra, loud)
        }

        fun take(): Array<FloatArray>? {
            if (frames.size < SPEECH_LEAST) return null
            listen()
            val (cepstra, loud) = cepstra(0, frames.size)
            val first = loud.indexOfFirst { it }
            val last = loud.indexOfLast { it }
            if (first < 0) return null
            val span = maxOf(0, first - 1)..minOf(loud.lastIndex, last + 1)
            if (span.count() !in TAKE_LEAST..TAKE_MOST) return null
            return level(cepstra.sliceArray(span), loud.copyOfRange(span.first, span.last + 1))
        }

        private fun cepstra(
            from: Int,
            to: Int,
        ): Pair<Array<FloatArray>, BooleanArray> {
            var peak = 0f
            for (i in from until to) peak = maxOf(peak, frames[i].average().toFloat())
            val least = peak * DEPTH + TINY
            val energy = FloatArray(to - from)
            val out =
                Array(to - from) { i ->
                    val power = frames[from + i]
                    val logs = FloatArray(MELS) { ln(maxOf(power[it] - floor[it], 0f) + floor[it] + least) }
                    energy[i] = logs.average().toFloat()
                    FloatArray(CEPSTRA) { q ->
                        var sum = 0f
                        val basis = COSINES[q]
                        for (m in 0 until MELS) sum += basis[m] * logs[m]
                        sum
                    }
                }
            val sorted = energy.sortedArray()
            val low = sorted[sorted.size / 10]
            val over = low + maxOf(LOUD_OVER, (sorted.last() - low) * LOUD_PART)
            return out to BooleanArray(energy.size) { energy[it] > over }
        }

        private fun level(
            cepstra: Array<FloatArray>,
            loud: BooleanArray,
        ): Array<FloatArray> {
            val mean = FloatArray(CEPSTRA)
            val count = loud.count { it }.coerceAtLeast(1)
            for (i in cepstra.indices) if (loud[i]) for (q in 0 until CEPSTRA) mean[q] += cepstra[i][q] / count
            return Array(cepstra.size) { i ->
                val here = cepstra[i]
                val before = cepstra[maxOf(0, i - 1)]
                val after = cepstra[minOf(cepstra.lastIndex, i + 1)]
                val v = FloatArray(SIZE)
                var length = 0f
                for (q in 0 until CEPSTRA) {
                    v[q] = here[q] - mean[q]
                    v[CEPSTRA + q] = (after[q] - before[q]) * MOVING
                    length += v[q] * v[q] + v[CEPSTRA + q] * v[CEPSTRA + q]
                }
                val by = 1 / maxOf(sqrt(length), 1e-3f)
                for (q in v.indices) v[q] *= by
                v
            }
        }
    }

    companion object {
        const val RATE = 16_000
        const val TAKES = 5

        private const val VERSION = 2
        private const val WITHOUT_VOICE = 1
        private const val WINDOW = 400
        private const val FFT = 512
        private const val HOP = 320
        private const val MELS = 40
        private const val CEPSTRA = 19
        private const val SIZE = CEPSTRA * 2
        private const val KEPT = 250
        private const val SPAN = 55
        private const val SPAN_OVER = 10
        private const val SPEECH_LEAST = 20
        private const val LOUD_LEAST = 8
        private const val TAKE_LEAST = 14
        private const val TAKE_MOST = 80
        private const val FLOOR_EVERY = 25
        private const val FLOOR_LEAST = 100
        private const val FLOOR_PART = 8
        private const val FLOOR_OVER = 1.5f
        private const val DEPTH = 1e-4f
        private const val TINY = 1e-9f
        private const val LOUD_OVER = 0.5f
        private const val LOUD_PART = 0.3f
        private const val MOVING = 0.375f
        private const val STRETCH = 0.3f
        private const val NEAREST = 2
        private const val LATELY = 5
        private const val LOOSER = 0.2f
        private const val CLOSE_LEAST = 0.38f
        private const val CLOSE_MOST = 0.46f
        private const val STRICTER = 0.06f
        private const val SURE_MOST = 0.24f
        private const val ALONE_MOST = 0.3f

        fun load(from: File): VoicePrint? =
            runCatching {
                DataInputStream(from.inputStream().buffered()).use { input ->
                    val version = input.readInt()
                    check(version == VERSION || version == WITHOUT_VOICE)
                    val takes = List(input.readInt()) { Array(input.readInt()) { FloatArray(SIZE) { input.readFloat() } } }
                    val heardAs = List(input.readInt()) { input.readUTF() }
                    val voice = if (version == WITHOUT_VOICE) 0 else input.readInt()
                    VoicePrint(takes, heardAs, if (voice == 0) null else FloatArray(voice) { input.readFloat() })
                }
            }.getOrNull()

        fun apart(
            a: Array<FloatArray>,
            b: Array<FloatArray>,
        ): Float = (path(a, b, anywhere = false).last() + path(b, a, anywhere = false).last()) / 2

        private fun ends(
            take: Array<FloatArray>,
            now: Array<FloatArray>,
        ): Float = path(take, now, anywhere = true).let { costs -> (maxOf(0, costs.size - LATELY) until costs.size).minOf { costs[it] } }

        private fun path(
            take: Array<FloatArray>,
            now: Array<FloatArray>,
            anywhere: Boolean,
        ): FloatArray {
            var before = FloatArray(take.size) { FAR }
            var here = FloatArray(take.size)
            return FloatArray(now.size) { j ->
                for (i in take.indices) {
                    val cost = 1 - dot(take[i], now[j])
                    val best =
                        if (i == 0) {
                            if (anywhere || j == 0) 0f else before[0] + STRETCH * cost
                        } else {
                            minOf(before[i - 1], here[i - 1] + STRETCH * cost, before[i] + STRETCH * cost)
                        }
                    here[i] = best + cost
                }
                val done = here
                here = before
                before = done
                done[take.lastIndex] / take.size
            }
        }

        private const val FAR = 1e9f

        private fun dot(
            a: FloatArray,
            b: FloatArray,
        ): Float {
            var sum = 0f
            for (i in a.indices) sum += a[i] * b[i]
            return sum
        }

        private val HANN = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / (WINDOW - 1))).toFloat() }
        private val TURN_COS = FloatArray(FFT / 2) { cos(2 * PI * it / FFT).toFloat() }
        private val TURN_SIN = FloatArray(FFT / 2) { -sin(2 * PI * it / FFT).toFloat() }
        private val COSINES = Array(CEPSTRA) { q -> FloatArray(MELS) { (cos(PI * (q + 1) * (it + 0.5) / MELS) * sqrt(2.0 / MELS)).toFloat() } }
        private val BANDS: Array<Pair<Int, FloatArray>> =
            run {
                fun mel(hz: Double) = 1127 * ln(1 + hz / 700)
                val edges = DoubleArray(MELS + 2) { 700 * (exp((mel(80.0) + (mel(7600.0) - mel(80.0)) * it / (MELS + 1)) / 1127) - 1) / RATE * FFT }
                Array(MELS) { m ->
                    val first = edges[m].toInt()
                    first to FloatArray(edges[m + 2].toInt() - first + 1) { k -> minOf((first + k - edges[m]) / (edges[m + 1] - edges[m]), (edges[m + 2] - first - k) / (edges[m + 2] - edges[m + 1])).coerceAtLeast(0.0).toFloat() }
                }
            }

        private fun mels(samples: FloatArray): FloatArray {
            val re = FloatArray(FFT)
            val im = FloatArray(FFT)
            for (i in 0 until FFT) {
                val from = Integer.reverse(i) ushr (32 - 9)
                if (from < WINDOW) re[i] = samples[from] * HANN[from]
            }
            var half = 1
            while (half < FFT) {
                val step = FFT / (half * 2)
                for (start in 0 until FFT step half * 2) {
                    for (k in 0 until half) {
                        val a = start + k
                        val b = a + half
                        val c = TURN_COS[k * step]
                        val s = TURN_SIN[k * step]
                        val r = re[b] * c - im[b] * s
                        val i = re[b] * s + im[b] * c
                        re[b] = re[a] - r
                        im[b] = im[a] - i
                        re[a] += r
                        im[a] += i
                    }
                }
                half *= 2
            }
            return FloatArray(MELS) { m ->
                val (first, weights) = BANDS[m]
                var sum = 0f
                for (k in weights.indices) {
                    val at = first + k
                    sum += weights[k] * (re[at] * re[at] + im[at] * im[at])
                }
                sum
            }
        }
    }
}
