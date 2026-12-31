package dev.omalauncher.skydive

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class SelfTest(
    private val fast: FastModel,
    private val control: () -> ScreenControl?,
    private val reachesLive: suspend () -> String?,
    private val hears: suspend () -> Heard,
    private val now: () -> Long = SystemClock::uptimeMillis,
    private val picture: () -> ByteArray = ::board,
) {
    enum class Part { Steps, Aim, Look, Read, Taps, Live, Hearing }

    enum class Verdict { Good, Slow, Bad }

    enum class Trouble { None, NoKey, Limited, Refused, Unreachable, Nonsense, NoAccess, NotLanded, Missed, NoEars, Silence, Misheard, SlowLook, Unread }

    class Result(
        val part: Part,
        val verdict: Verdict,
        val ms: Long,
        val trouble: Trouble = Trouble.None,
        val detail: String = "",
    ) {
        override fun toString() = "${part.name.lowercase()}: ${verdict.name.lowercase()}, $ms ms" + (if (trouble == Trouble.None) "" else ", ${trouble.name}") + if (detail.isEmpty()) "" else ", $detail"
    }

    class Heard(
        val ears: Boolean,
        val said: String?,
        val ms: Long,
    )

    interface Board {
        suspend fun show(at: Pair<Int, Int>)

        fun touched(): Pair<Float, Float>?

        fun clear()
    }

    suspend fun run(
        scope: CoroutineScope,
        board: Board,
        began: (Part) -> Unit,
        ended: (Result) -> Unit,
    ) {
        for (part in Part.entries) {
            began(part)
            val result =
                try {
                    when (part) {
                        Part.Steps -> steps(scope)
                        Part.Aim -> aim(scope)
                        Part.Look -> look()
                        Part.Read -> read()
                        Part.Taps -> taps(board)
                        Part.Live -> live()
                        Part.Hearing -> hearing()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FastModel.Refused) {
                    Result(part, Verdict.Bad, 0, if (e.code == 0) Trouble.NoKey else if (e.code == 429) Trouble.Limited else Trouble.Refused, e.message.orEmpty())
                } catch (e: IOException) {
                    Result(part, Verdict.Bad, 0, Trouble.Unreachable, e.message.orEmpty())
                } catch (e: Exception) {
                    Result(part, Verdict.Bad, 0, Trouble.Refused, e.message ?: e.javaClass.simpleName)
                }
            ended(result)
        }
        board.clear()
    }

    private class Answer(
        val lines: List<List<String>>,
        val firstMs: Long,
        val by: String,
    )

    private suspend fun ask(
        scope: CoroutineScope,
        request: FastModel.Request,
    ): Answer {
        val began = now()
        var first = 0L
        val got = ArrayList<List<String>>()
        val lines = fast.start(scope, request)
        try {
            while (true) {
                val line = lines.next() ?: break
                if (first == 0L) first = now() - began
                (Errand.read(line) as? Errand.Line.Step)?.let { got += it.words }
            }
            return Answer(got, first, lines.by)
        } finally {
            lines.stop()
        }
    }

    private suspend fun steps(scope: CoroutineScope): Result {
        val times = ArrayList<Long>()
        var by = ""
        repeat(TRIES) {
            val a = ask(scope, FastModel.Request(Errand.INSTRUCTION, "Goal: open the settings\n\nDone so far: nothing\n\nOn the screen now: Home\n[1] button \"Camera\"\n[2] button \"Settings\"\n[3] button \"Clock\""))
            val right = a.lines.firstOrNull()?.let { it[0] == "open" || (it[0] == "tap" && (it.last() == "2" || it.last().equals("settings", ignoreCase = true))) } == true
            if (!right) return Result(Part.Steps, Verdict.Bad, a.firstMs, Trouble.Nonsense, a.by)
            times += a.firstMs
            by = a.by
        }
        val best = times.min()
        val limited = System.currentTimeMillis() - fast.limitedAt < LIMITED_MS
        return Result(Part.Steps, if (limited || best > SLOW_STEP_MS) Verdict.Slow else Verdict.Good, best, if (limited) Trouble.Limited else Trouble.None, "$by, ${times.joinToString("/")} ms")
    }

    private suspend fun aim(scope: CoroutineScope): Result {
        val a = ask(scope, FastModel.Request(Errand.INSTRUCTION, "Goal: tap the ${SHAPES.joinToString(", then the ") { it.name }}. Give all the taps at once.\n\nDone so far: nothing\n\nOn the screen now: see the picture; nothing useful is listed", picture(), FastModel.Level.Sharp))
        val points = a.lines.filter { it[0] == "tap" && it.size == 3 && it.drop(1).all { w -> w.endsWith('%') } }.map { it[1].dropLast(1).toFloat() * 10 to it[2].dropLast(1).toFloat() * 10 }
        if (points.size != SHAPES.size) return Result(Part.Aim, Verdict.Bad, a.firstMs, Trouble.Nonsense, "${a.by}, ${points.size} of ${SHAPES.size}")
        val off = SHAPES.zip(points).map { (s, p) -> hypot((p.first - s.x) * WIDTH / 1000, (p.second - s.y) * HEIGHT / 1000) }
        val hits = off.count { it <= RADIUS }
        val detail = "${a.by}, $hits of ${SHAPES.size}, off by ${off.joinToString("/") { it.roundToInt().toString() }} of ${RADIUS.roundToInt()}"
        return Result(Part.Aim, if (hits < SHAPES.size) Verdict.Bad else if (a.firstMs > SLOW_AIM_MS) Verdict.Slow else Verdict.Good, a.firstMs, if (hits < SHAPES.size) Trouble.Missed else Trouble.None, detail)
    }

    private suspend fun look(): Result {
        val c = control() ?: return Result(Part.Look, Verdict.Bad, 0, Trouble.NoAccess)
        val times = ArrayList<Long>()
        repeat(LOOKS) {
            val began = now()
            c.look(SHOT_EDGE) ?: return Result(Part.Look, Verdict.Bad, now() - began, Trouble.NoAccess)
            times += now() - began
        }
        val usual = times.drop(1).sorted().let { it[it.size / 2] }
        val slow = usual > SLOW_LOOK_MS
        return Result(Part.Look, if (slow) Verdict.Slow else Verdict.Good, usual, if (slow) Trouble.SlowLook else Trouble.None, "${times.joinToString("/")} ms")
    }

    private suspend fun read(): Result {
        val c = control() ?: return Result(Part.Read, Verdict.Bad, 0, Trouble.NoAccess)
        val (width, height) = c.size() ?: return Result(Part.Read, Verdict.Bad, 0, Trouble.NoAccess)
        val picture = c.look(SHOT_EDGE) ?: return Result(Part.Read, Verdict.Bad, 0, Trouble.NoAccess)
        val shown = ScreenView(c.front() ?: ScreenApp("", ""), width, height, keyboard = false, nodes = emptyList())
        val began = now()
        val words = c.written(shown, picture).nodes.size
        val ms = now() - began
        return Result(Part.Read, if (words == 0) Verdict.Bad else if (ms > SLOW_READ_MS) Verdict.Slow else Verdict.Good, ms, if (words == 0) Trouble.Unread else Trouble.None, "$words words")
    }

    private suspend fun taps(board: Board): Result {
        val c = control() ?: return Result(Part.Taps, Verdict.Bad, 0, Trouble.NoAccess)
        val (width, height) = c.size() ?: return Result(Part.Taps, Verdict.Bad, 0, Trouble.NoAccess)
        val near = minOf(width, height) * NEAR
        var longest = 0L
        for ((px, py) in PLACES) {
            val at = (width * px / 1000) to (height * py / 1000)
            board.show(at)
            delay(SHOWN_MS)
            val began = now()
            c.tap(at.first, at.second)
            val touched = withTimeoutOrNull(LANDS_MS) {
                while (board.touched() == null) delay(STEP_MS)
                board.touched()
            } ?: return Result(Part.Taps, Verdict.Bad, now() - began, Trouble.NotLanded, "at $px $py of ${width}x$height")
            longest = maxOf(longest, now() - began)
            val off = hypot(touched.first - at.first, touched.second - at.second)
            if (off > near) return Result(Part.Taps, Verdict.Bad, longest, Trouble.Missed, "off by ${off.roundToInt()} px at $px $py of ${width}x$height")
        }
        board.clear()
        return Result(Part.Taps, if (longest > SLOW_TAP_MS) Verdict.Slow else Verdict.Good, longest, detail = "${width}x$height")
    }

    private suspend fun live(): Result {
        val began = now()
        val problem = reachesLive()
        val ms = now() - began
        return if (problem != null) Result(Part.Live, Verdict.Bad, ms, Trouble.Refused, problem) else Result(Part.Live, if (ms > SLOW_LIVE_MS) Verdict.Slow else Verdict.Good, ms)
    }

    private suspend fun hearing(): Result {
        val h = hears()
        val said = h.said
        return when {
            !h.ears -> Result(Part.Hearing, Verdict.Bad, 0, Trouble.NoEars)
            said == null -> Result(Part.Hearing, Verdict.Bad, h.ms, Trouble.Silence)
            !AskFirst.saidYes(said) -> Result(Part.Hearing, Verdict.Slow, h.ms, Trouble.Misheard, said.take(HEARD_KEPT))
            else -> Result(Part.Hearing, Verdict.Good, h.ms)
        }
    }

    internal class Shape(
        val name: String,
        val x: Int,
        val y: Int,
        val color: Int,
    )

    companion object {
        private const val TRIES = 3
        private const val SLOW_STEP_MS = 2_000L
        private const val SLOW_AIM_MS = 6_000L
        private const val LOOKS = 6
        private const val SLOW_LOOK_MS = 150L
        private const val SLOW_READ_MS = 1_000L
        private const val SLOW_TAP_MS = 900L
        private const val SLOW_LIVE_MS = 4_000L
        private const val LIMITED_MS = 60_000L
        private const val SHOWN_MS = 250L
        private const val LANDS_MS = 3_000L
        private const val STEP_MS = 10L
        private const val HEARD_KEPT = 60
        private const val NEAR = 0.04f
        private const val WIDTH = 720
        private const val HEIGHT = 1568
        private const val RADIUS = 46f
        private val PLACES = listOf(200 to 300, 780 to 480, 400 to 720)

        internal val SHAPES =
            listOf(
                Shape("green circle", 230, 310, Color.rgb(40, 170, 80)),
                Shape("blue square", 760, 480, Color.rgb(50, 90, 220)),
                Shape("red triangle", 420, 800, Color.rgb(215, 50, 50)),
            )

        internal fun board(): ByteArray {
            val b = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            canvas.drawColor(Color.rgb(236, 232, 222))
            val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            for (s in SHAPES) {
                ink.color = s.color
                val x = s.x * WIDTH / 1000f
                val y = s.y * HEIGHT / 1000f
                when {
                    "circle" in s.name -> canvas.drawCircle(x, y, RADIUS, ink)
                    "square" in s.name -> canvas.drawRect(x - RADIUS, y - RADIUS, x + RADIUS, y + RADIUS, ink)
                    else ->
                        canvas.drawPath(
                            Path().apply {
                                moveTo(x, y - RADIUS)
                                lineTo(x + RADIUS, y + RADIUS)
                                lineTo(x - RADIUS, y + RADIUS)
                                close()
                            },
                            ink,
                        )
                }
            }
            val out = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, 80, out)
            b.recycle()
            return out.toByteArray()
        }
    }
}
