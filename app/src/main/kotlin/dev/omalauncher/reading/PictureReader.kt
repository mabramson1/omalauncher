package dev.omalauncher.reading

import androidx.annotation.WorkerThread
import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import dev.omalauncher.speed.Boost
import dev.omalauncher.speed.Tuned
import kotlin.math.min

internal fun Word.on(
    p: Pixels,
    view: ScreenView,
): ScreenNode {
    fun x(at: Int) = at * view.width / p.width

    fun y(at: Int) = at * view.height / p.height
    return ScreenNode("Word", text, "", "", listOf(x(left), y(top), x(right), y(bottom)), click = true, pictured = true)
}

internal class PictureReader(
    private val file: (String) -> ByteArray,
    private val scope: CoroutineScope,
    private val starts: () -> Boolean = Onnx::start,
    private val patienceMs: Long = 2_500,
    private val threads: () -> Int = { min(Runtime.getRuntime().availableProcessors(), Tuned.USUAL_THREADS) },
    private val boost: (Set<Int>) -> Boost? = { null },
) {
    private var idle: Job? = null

    private var late: Job? = null

    suspend fun words(p: Pixels): List<Word> {
        if (late?.isActive == true) return emptyList()
        idle?.cancel()
        val work = scope.async(Dispatchers.Default) { read(p) }
        val found = withTimeoutOrNull(patienceMs) { work.await() }
        if (found == null) late = work
        idle =
            scope.launch(Dispatchers.Default) {
                delay(IDLE_MS)
                close()
            }
        return found.orEmpty()
    }

    private class Models(
        val finds: Onnx,
        val reads: Onnx,
        val letters: List<String>,
        val threads: Set<Int>,
    )

    private var models: Models? = null
    private var broken = false
    private var last: Pair<Int, List<Word>>? = null

    @Synchronized
    @WorkerThread
    fun read(p: Pixels): List<Word> {
        val same = p.argb.contentHashCode()
        last?.let { (was, words) -> if (was == same) return words }
        val m = models() ?: return emptyList()
        val boosted = boost(m.threads)
        return try {
            words(p, m, boosted).also { last = same to it }
        } finally {
            boosted?.close()
        }
    }

    private fun words(
        p: Pixels,
        m: Models,
        boost: Boost?,
    ): List<Word> {
        val spots = spots(m, p, boost)
        val words = ArrayList<Word>()
        val byWidth = spots.sortedBy(Lettering::lineWidth)
        var from = 0
        while (from < byWidth.size) {
            var to = from + 1
            while (to < byWidth.size && to - from < MOST_AT_ONCE && (to - from + 1) * Lettering.lineWidth(byWidth[to]) <= WIDTH_AT_ONCE) to++
            words += lines(m, p, byWidth.subList(from, to), boost)
            from = to
        }
        return Lettering.joined(words)
    }

    private fun spots(
        m: Models,
        p: Pixels,
        boost: Boost?,
    ): List<Spot> {
        val (width, height) = Lettering.finds(p.width, p.height)
        val planes = Lettering.planes(Lettering.scaled(p, 0, 0, p.width, p.height, width, height), FINDS_MEAN, FINDS_SPREAD)
        val said = boost.around { m.finds.run(planes, 1, height, width) } ?: return emptyList()
        return if (said.data.size < width * height) emptyList() else Lettering.spots(said.data, width, height, p.width, p.height)
    }

    private fun lines(
        m: Models,
        p: Pixels,
        spots: List<Spot>,
        boost: Boost?,
    ): List<Word> {
        val widest = Lettering.lineWidth(spots.last())
        val plane = Lettering.LINE * widest
        val input = FloatArray(spots.size * 3 * plane)
        for ((i, s) in spots.withIndex()) {
            val width = Lettering.lineWidth(s)
            Lettering.planes(Lettering.scaled(p, s.left, s.top, s.width, s.height, width, Lettering.LINE), HALF, HALF, input, i * 3 * plane, plane, width, widest)
        }
        val said = boost.around { m.reads.run(input, spots.size, Lettering.LINE, widest) } ?: return emptyList()
        val (_, steps, classes) = said.shape
        if (classes != m.letters.size + 2) return emptyList()
        return spots.mapIndexedNotNull { i, s ->
            val used = min(steps, steps * Lettering.lineWidth(s) / widest + 1)
            Lettering.text(said.data, used, m.letters, i * steps * classes).takeIf { t -> t.any(Char::isLetterOrDigit) }?.let { Word(it, s.left, s.top, s.right, s.bottom) }
        }
    }

    private fun models(): Models? {
        models?.let { return it }
        if (broken) return null
        if (!starts()) return null.also { broken = true }
        val threads = threads()
        val before = Boost.threads()
        val made =
            runCatching {
                val finds = Onnx.open(file("find.onnx"), threads) ?: return@runCatching null
                val reads = Onnx.open(file("read.onnx"), threads) ?: return@runCatching null.also { finds.close() }
                Models(finds, reads, file("letters.txt").decodeToString().split('\n').filter { it.isNotEmpty() }, Boost.threads() - before)
            }.getOrNull()
        broken = made == null
        models = made
        return made
    }

    @Synchronized
    fun close() {
        models?.let {
            it.finds.close()
            it.reads.close()
        }
        models = null
        last = null
    }

    private companion object {
        val FINDS_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val FINDS_SPREAD = floatArrayOf(0.229f, 0.224f, 0.225f)
        val HALF = floatArrayOf(0.5f, 0.5f, 0.5f)
        const val MOST_AT_ONCE = 8
        const val WIDTH_AT_ONCE = 2400
        const val IDLE_MS = 90_000L
    }
}

private fun <T> Boost?.around(work: () -> T): T = if (this == null) work() else run(work)
