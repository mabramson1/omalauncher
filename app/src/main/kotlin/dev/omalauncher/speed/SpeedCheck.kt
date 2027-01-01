package dev.omalauncher.speed

import android.app.ActivityManager
import android.app.ApplicationStartInfo
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Display
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.BuildConfig
import dev.omalauncher.MainActivity
import dev.omalauncher.R
import dev.omalauncher.linux.Pixels
import dev.omalauncher.reading.PictureReader
import dev.omalauncher.system.ChildLimit
import dev.omalauncher.system.PowerSaver
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style
import dev.omalauncher.voice.OwnRecognizer
import dev.omalauncher.voice.ParakeetModel
import dev.omalauncher.voice.SpeechModel
import dev.omalauncher.voice.TinyAsrModel
import dev.omalauncher.voice.SherpaVoice
import dev.omalauncher.voice.SupertonicModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

internal class SpeedCheck(
    private val context: Context,
    private val scope: CoroutineScope,
    private val readingFile: (String) -> ByteArray,
    private val childLimit: ChildLimit,
    private val compiler: Compiler,
    private val backToSettings: () -> Unit,
) {
    class HomeFrames(
        val pages: FrameTally.Sum?,
        val drawer: FrameTally.Sum?,
    )

    private val prefs = context.getSharedPreferences("speed", Context.MODE_PRIVATE)

    @get:StringRes
    var step by mutableStateOf<Int?>(null)
        private set

    var report by mutableStateOf(prefs.getString(REPORT, null))
        private set

    var before by mutableStateOf(prefs.getString(BEFORE, null))
        private set

    var wantsHome by mutableStateOf<CompletableDeferred<HomeFrames>?>(null)
        private set

    private var work: Job? = null

    @MainThread
    fun start() {
        if (work?.isActive == true) return
        work =
            scope.launch {
                try {
                    val lines = lines()
                    prefs.edit { putString(BEFORE, report).putString(REPORT, lines) }
                    before = report
                    report = lines
                } finally {
                    step = null
                    wantsHome = null
                }
            }
    }

    @MainThread
    fun stop() {
        work?.cancel()
    }

    private suspend fun lines(): String {
        val out = ArrayList<String>()
        val heat = heat()
        out += "Omalauncher ${BuildConfig.VERSION_NAME} speed check, ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}"
        out += phone()
        compiler.look()
        out += "code: " + if (compiler.state == Compiled.Running) "compiled" else "not compiled, so frames come slower than they will"
        out += settings()
        step = R.string.speed_step_home
        val home = home()
        backToSettings()
        out += frames("pages", home?.pages)
        out += frames("drawer", home?.drawer)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) out += starts()
        out += stage(R.string.speed_step_reading, "reading words off a picture") { reading { ensureActive() } }
        for (model in listOfNotNull(TinyAsrModel.of(Locale.getDefault()), ParakeetModel).filter { it.files.downloaded(context) }) {
            out += stage(R.string.speed_step_hearing, "hearing") { hearing(model) { ensureActive() } }
        }
        if (SupertonicModel.files.downloaded(context)) {
            out += stage(R.string.speed_step_speaking, "speaking") { speaking { ensureActive() } }
        }
        out += memory()
        out += "heat: $heat before, ${heat()} after"
        out += "background: ${limit(context).name.lowercase()}, bucket ${bucket(context)}, child process limit ${childLimit.read().name.lowercase()}"
        return out.joinToString("\n")
    }

    private suspend fun stage(
        @StringRes named: Int,
        what: String,
        times: CoroutineScope.() -> String,
    ): String {
        step = named
        val run = scope.async(Dispatchers.Default) { runCatching { times() } }
        try {
            val said = withTimeoutOrNull(STAGE_MS) { run.await() } ?: return "$what: took too long, nothing changed"
            return said.getOrElse { "$what: failed, $it" }
        } finally {
            run.cancel()
        }
    }

    private fun phone(): String {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE
        val rates = display.supportedModes.filter { it.physicalWidth == display.mode.physicalWidth }.map { Math.round(it.refreshRate) }.distinct().sorted()
        return "phone: ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, $chip, ${Runtime.getRuntime().availableProcessors()} cores\n" +
            "screen: ${display.mode.physicalWidth}x${display.mode.physicalHeight} at ${Math.round(display.mode.refreshRate)} Hz, offers $rates, density ${context.resources.displayMetrics.densityDpi}"
    }

    private fun settings(): String {
        val style = LauncherStyle.tuned
        return "set: ${LauncherStyle.auto?.let { "${it.name.lowercase()} preset by itself, " }.orEmpty()}frame rate ${style[Style.FRAME_RATE]}, animations ${style[Style.ANIMATION_SPEED]}, frosted ${style[Style.TILE_FROST]}, boxes ${style[Style.BOXES_LIVE]} at ${style[Style.BOX_RATE]}, battery saver ${PowerSaver.on}, charging ${PowerSaver.plugged}"
    }

    private fun frames(
        what: String,
        sum: FrameTally.Sum?,
    ) = if (sum == null) "$what: not measured" else "$what: ${sum.frames} frames, half under ${ms(sum.half)}, 95% under ${ms(sum.most)}, ${ms(sum.late, "%")} late, ${sum.skipped} skipped; of a usual one ${ms(sum.main)} app, ${ms(sum.render)} drawing, ${ms(sum.gpu)} graphics chip"

    private fun ms(
        value: Double,
        unit: String = " ms",
    ) = String.format(Locale.ROOT, "%.1f", value) + unit

    private suspend fun home(): HomeFrames? {
        val answer = CompletableDeferred<HomeFrames>()
        wantsHome = answer
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return withTimeoutOrNull(HOME_MS) { answer.await() }.also { wantsHome = null }
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun starts(): String {
        val cold =
            context
                .getSystemService(ActivityManager::class.java)
                .getHistoricalProcessStartReasons(STARTS)
                .filter { it.startType == ApplicationStartInfo.START_TYPE_COLD }
                .mapNotNull {
                    val from = it.startupTimestamps[ApplicationStartInfo.START_TIMESTAMP_LAUNCH] ?: return@mapNotNull null
                    val to = it.startupTimestamps[ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME] ?: return@mapNotNull null
                    (to - from) / 1_000_000
                }
        return if (cold.isEmpty()) "cold starts: none noted by Android yet" else "cold starts to the first frame, newest first: ${cold.joinToString { "$it ms" }}"
    }

    @WorkerThread
    private fun reading(goesOn: () -> Unit): String {
        val page = pageOfText()

        fun time(
            threads: Int,
            boosted: Boolean,
        ): Long? {
            val reader = PictureReader(readingFile, scope, threads = { threads }, boost = { if (boosted) Boost.of(context, it) else null })
            try {
                var words = 0
                val first = timed { words = reader.read(page).size }
                if (words == 0) return null
                val rounds = if (first > LONG_MS) 1 else ROUNDS
                return (1..rounds)
                    .map { round ->
                        goesOn()
                        timed { reader.read(Pixels(page.width, page.height, page.argb.clone().also { it[round] = round })) }
                    }.sorted()[rounds / 2]
            } finally {
                reader.close()
            }
        }
        val times = Tuned.counts().mapNotNull { n -> time(n, boosted = false)?.let { n to it } }.toMap()
        val best = fewestFast(times) ?: return "reading words off a picture: not on this phone"
        Tuned.keepThreads(context, HeavyWork.Reading, best)
        val boosted = if (Boost.of(context, emptySet())?.also { it.close() } == null) null else time(best, boosted = true)
        val helps = boosted != null && helped(times.getValue(best), boosted)
        Tuned.keepBoost(context, helps)
        val boost = if (boosted == null) "Android offers no boost here" else "boosted $boosted ms, ${if (helps) "kept" else "not kept"}"
        return "reading words off a picture: ${said(times, best)}; $boost"
    }

    @WorkerThread
    private fun hearing(
        model: SpeechModel,
        goesOn: () -> Unit,
    ): String {
        val five = FloatArray(HEARD_RATE * 5) { i -> (sin(2 * PI * 180 * i / HEARD_RATE) * sin(2 * PI * 3 * i / HEARD_RATE) * 0.3).toFloat() }
        val times =
            Tuned.counts().associateWith { n ->
                goesOn()
                val recognizer = OwnRecognizer.open(context, model, n)
                try {
                    OwnRecognizer.textOf(recognizer, five)
                    timed { OwnRecognizer.textOf(recognizer, five) }
                } finally {
                    recognizer.release()
                }
            }
        val best = fewestFast(times) ?: Tuned.USUAL_THREADS
        if (model == ParakeetModel) Tuned.keepThreads(context, HeavyWork.Hearing, best)
        return "hearing 5 s of sound with ${if (model == ParakeetModel) "Parakeet" else "TinyASR"}: ${said(times, best)}"
    }

    @WorkerThread
    private fun speaking(goesOn: () -> Unit): String {
        var lasts = 0L
        val times =
            Tuned.counts().associateWith { n ->
                goesOn()
                val tts = SherpaVoice.open(context, n)
                try {
                    SherpaVoice.say(tts, SAID)
                    timed { lasts = SherpaVoice.say(tts, SAID) }
                } finally {
                    tts.release()
                }
            }
        val best = fewestFast(times) ?: Tuned.USUAL_THREADS
        Tuned.keepThreads(context, HeavyWork.Speaking, best)
        return "saying ${lasts / 100 / 10.0} s of speech: ${said(times, best)}"
    }

    private fun said(
        times: Map<Int, Long>,
        best: Int,
    ) = times.entries.joinToString { (n, took) -> "$n threads $took ms" } + "; uses $best"

    private fun memory(): String {
        val info = context.getSystemService(ActivityManager::class.java).getProcessMemoryInfo(intArrayOf(Process.myPid())).first()

        fun mb(name: String) = (info.getMemoryStat("summary.$name")?.toLongOrNull() ?: 0) / 1024
        return "memory: ${info.totalPss / 1024} MB, java ${mb("java-heap")}, native ${mb("native-heap")}, graphics ${mb("graphics")}, code ${mb("code")}"
    }

    private fun heat(): String {
        val power = context.getSystemService(PowerManager::class.java)
        val room = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) power.getThermalHeadroom(0).takeUnless(Float::isNaN) else null
        return HEATS.getOrElse(power.currentThermalStatus) { "unknown" } + (room?.let { String.format(Locale.ROOT, " (%.2f of the limit)", it) } ?: "")
    }

    private fun timed(work: () -> Unit): Long {
        val from = SystemClock.elapsedRealtime()
        work()
        return SystemClock.elapsedRealtime() - from
    }

    private fun pageOfText(): Pixels {
        val bitmap = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val ink =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 42f
            }
        for (line in 0 until PAGE_LINES) canvas.drawText("Line ${line + 1}: add oat milk to the basket", 60f, 120f + line * 72f, ink)
        val argb = IntArray(PAGE_WIDTH * PAGE_HEIGHT)
        bitmap.getPixels(argb, 0, PAGE_WIDTH, 0, 0, PAGE_WIDTH, PAGE_HEIGHT)
        bitmap.recycle()
        return Pixels(PAGE_WIDTH, PAGE_HEIGHT, argb)
    }

    companion object {
        private const val REPORT = "report"
        private const val BEFORE = "report-before"
        private const val HOME_MS = 60_000L
        private const val STARTS = 10
        private const val STAGE_MS = 90_000L
        private const val ROUNDS = 3
        private const val LONG_MS = 3_000L
        private const val HEARD_RATE = 16_000
        private const val SAID = "The quick check is done, and everything on this phone looks fine."
        private const val PAGE_WIDTH = 1080
        private const val PAGE_HEIGHT = 2340
        private const val PAGE_LINES = 10
        private val HEATS = listOf("cool", "light", "moderate", "severe", "critical", "emergency", "shutdown")

        fun bucket(context: Context): Int = context.getSystemService(UsageStatsManager::class.java)?.appStandbyBucket ?: 0

        fun limit(context: Context): BackgroundLimit = BackgroundLimit.of(context.getSystemService(ActivityManager::class.java).isBackgroundRestricted, bucket(context))
    }
}
