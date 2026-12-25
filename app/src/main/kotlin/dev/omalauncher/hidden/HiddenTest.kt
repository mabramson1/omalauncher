package dev.omalauncher.hidden

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.BuildConfig
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class HiddenTest(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    enum class Step { Idle, Pair, Entering, Running, Done }

    enum class Part { LetIn, Screen, ChromeOpens, ChromeReads, ChromeTaps, ChromeTypes, XOpens, XReads, XScrolls, XTaps, Yours, TakeOver }

    class Result(
        val part: Part,
        val good: Boolean?,
        val ms: Long,
        val detail: String,
    )

    var step by mutableStateOf(Step.Idle)
        private set

    var now by mutableStateOf<Part?>(null)
        private set

    var trouble by mutableStateOf<String?>(null)
        private set

    var live by mutableStateOf<Bitmap?>(null)
        private set

    val results = mutableStateListOf<Result>()

    val pictures = mutableStateListOf<Pair<String, Bitmap>>()

    private val key by lazy { AdbKey.kept(File(context.noBackupFilesDir, "adb-key")) }
    private val lines = ArrayList<String>()
    private val finder = AdbFinder(context, ::log)
    private var job: Job? = null
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val launched = HashSet<String>()

    private fun log(line: String) {
        synchronized(lines) { lines += "${SystemClock.elapsedRealtime()} $line" }
        Log.i(TAG, line)
    }

    fun report(): String =
        buildString {
            appendLine("Omalauncher+ ${BuildConfig.VERSION_NAME}, background screen test")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.DISPLAY}")
            for (r in results) appendLine("${if (r.good == null) "skipped" else if (r.good) "ok" else "FAILED"} ${r.part} ${r.ms} ms ${r.detail}")
            appendLine()
            synchronized(lines) { lines.forEach(::appendLine) }
        }

    @MainThread
    fun start() {
        if (job?.isActive == true) return
        results.clear()
        pictures.clear()
        launched.clear()
        synchronized(lines) { lines.clear() }
        trouble = null
        live = null
        job =
            scope.launch {
                try {
                    val link = letIn()
                    try {
                        step = Step.Running
                        run(link)
                    } finally {
                        withContext(Dispatchers.IO) { link.close() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("stopped: ${e.stackTraceToString()}")
                    trouble = e.message ?: e.javaClass.simpleName
                } finally {
                    HiddenCode.away(context)
                    finder.stop()
                    now = null
                    step = if (results.isEmpty() && trouble == null) Step.Idle else Step.Done
                }
            }
    }

    @MainThread
    fun stop() {
        job?.cancel()
    }

    private var code: String? = null

    @MainThread
    fun entered(typed: String) {
        code = typed.filter(Char::isDigit)
        log("a code of ${code?.length} digits")
    }

    private suspend fun letIn(): AdbLink {
        finder.start()
        val from = SystemClock.elapsedRealtime()
        var shown: AdbFinder.Found? = null
        var paired = false
        var refusedAt: Int? = null
        code = null
        while (true) {
            val at = finder.debugging.value
            if (at != null && at.port != refusedAt) {
                try {
                    val link = connected(at)
                    HiddenCode.away(context)
                    results += Result(Part.LetIn, true, SystemClock.elapsedRealtime() - from, if (paired) "paired" else "known")
                    return link
                } catch (e: IOException) {
                    log("not let in: $e")
                    refusedAt = at.port
                }
            }
            if (step != Step.Pair && SystemClock.elapsedRealtime() - from > KNOWN_MS) step = Step.Pair
            val pairing = finder.pairing.value
            if (pairing != null && pairing !== shown) {
                step = Step.Pair
                shown = pairing
                HiddenCode.ask(context, wrong = false)
            }
            val typed = code
            if (typed != null && pairing != null) {
                code = null
                step = Step.Entering
                try {
                    withContext(Dispatchers.IO) { hosts(pairing).firstWorking { AdbPairing(key).pair(it, typed) } }
                    log("paired")
                    paired = true
                    refusedAt = null
                    trouble = null
                    HiddenCode.done(context)
                } catch (e: AdbPairing.WrongCode) {
                    log("wrong code")
                    trouble = context.getString(R.string.hidden_wrong_code)
                    HiddenCode.ask(context, wrong = true)
                } catch (e: IOException) {
                    log("pairing failed: $e")
                    trouble = e.message
                    HiddenCode.ask(context, wrong = true)
                }
                step = Step.Pair
            }
            delay(LOOK_MS)
        }
    }

    private fun hosts(at: AdbFinder.Found) = listOf(InetSocketAddress(InetAddress.getByName("127.0.0.1"), at.port), InetSocketAddress(at.host, at.port))

    private fun <T> List<InetSocketAddress>.firstWorking(use: (InetSocketAddress) -> T): T {
        val (first, second) = this
        return try {
            use(first).also { log("over this phone's own address") }
        } catch (e: AdbPairing.WrongCode) {
            throw e
        } catch (e: IOException) {
            log("own address: $e")
            use(second).also { log("over the Wi-Fi address") }
        }
    }

    private suspend fun connected(at: AdbFinder.Found): AdbLink = withContext(Dispatchers.IO) { hosts(at).firstWorking { AdbLink.to(it, key) } }

    private suspend fun shell(
        link: AdbLink,
        command: String,
    ): String = withContext(Dispatchers.IO) { link.run(command) }.trim()

    private suspend fun part(
        part: Part,
        work: suspend () -> String,
    ): Boolean {
        now = part
        val from = SystemClock.elapsedRealtime()
        val result =
            try {
                Result(part, true, 0, work())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result(part, false, 0, e.message ?: e.javaClass.simpleName)
            }
        val ms = SystemClock.elapsedRealtime() - from
        results += Result(part, result.good, ms, result.detail)
        log("$part ${result.good} $ms ms ${result.detail}")
        return result.good == true
    }

    private fun skip(
        vararg parts: Part,
        why: String,
    ) = parts.forEach { results += Result(it, null, 0, why) }

    private class Off(
        why: String,
    ) : Exception(why)

    private suspend fun run(link: AdbLink) {
        val service = ScreenAgent.service ?: throw Off(context.getString(R.string.hidden_needs_access))
        log("shell: ${shell(link, "id")}")
        val main = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = context.createDisplayContext(main).resources.displayMetrics
        val real = android.graphics.Point().also { @Suppress("DEPRECATION") main.getRealSize(it) }
        val width = minOf(real.x, real.y)
        val height = maxOf(real.x, real.y)
        var made: HiddenScreen? = null
        part(Part.Screen) {
            val s = withContext(Dispatchers.IO) { HiddenScreen.made(context, link, width, height, size.densityDpi) }
            made = s
            "display ${s.id}, ${width}x$height at ${size.densityDpi}, ${s.how}"
        }
        val screen = made ?: return skip(*Part.entries.drop(2).toTypedArray(), why = "no hidden screen")
        val eyes = HiddenEyes(service, screen.id)
        val watch = Watch(eyes)
        val watching = scope.launch { watch.go() }
        val filming =
            scope.launch {
                while (true) {
                    live = runCatching { withContext(Dispatchers.IO) { screen.shot() } }.getOrNull() ?: live
                    delay(FILM_MS)
                }
            }
        try {
            if (installed(CHROME)) chrome(link, eyes) else skip(Part.ChromeOpens, Part.ChromeReads, Part.ChromeTaps, Part.ChromeTypes, why = "not installed")
            photo(screen, "Chrome")
            if (installed(X)) x(link, eyes, width, height) else skip(Part.XOpens, Part.XReads, Part.XScrolls, Part.XTaps, why = "not installed")
            photo(screen, "X")
            log("on screens: ${shell(link, "dumpsys activity activities | grep -E 'Display #|ResumedActivity' | head -20").replace('\n', '|')}")
            part(Part.Yours) { watch.verdict() }
            watching.cancel()
            val last = listOf(X, CHROME).firstOrNull { it in eyes.shown() }
            if (last == null) skip(Part.TakeOver, why = "nothing to take over") else part(Part.TakeOver) { takenOver(link, eyes, last) }
        } finally {
            watching.cancel()
            filming.cancel()
            withContext(Dispatchers.IO) { screen.close() }
        }
        HiddenCode.finished(context, results.all { it.good != false })
    }

    private suspend fun photo(
        screen: HiddenScreen,
        of: String,
    ) {
        runCatching { withContext(Dispatchers.IO) { screen.shot() } }.onFailure { log("no picture: $it") }.getOrNull()?.let {
            log("picture of $of, ${colors(it)} colors")
            pictures += of to it
        }
    }

    private fun colors(b: Bitmap): Int {
        val seen = HashSet<Int>()
        for (x in 0 until b.width step b.width / 24) for (y in 0 until b.height step b.height / 48) seen += b.getPixel(x, y)
        return seen.size
    }

    private suspend fun chrome(
        link: AdbLink,
        eyes: HiddenEyes,
    ) {
        val open = "am start -W --display ${eyes.on} -a android.intent.action.VIEW -d https://example.com/ -p $CHROME"
        if (!part(Part.ChromeOpens) { opened(link, eyes, CHROME, open) }) return skip(Part.ChromeReads, Part.ChromeTaps, Part.ChromeTypes, why = "it didn't open there")
        val read = part(Part.ChromeReads) { pageRead(eyes) }
        if (read) {
            part(Part.ChromeTaps) {
                val before = eyes.texts(CHROME)
                val linkNode = eyes.nodes(CHROME).firstOrNull { n -> eyes.label(n)?.let { MORE.containsMatchIn(it) } == true } ?: throw Off("no link on the page")
                pressed(eyes, linkNode)
                until(PAGE_MS, "nothing changed after the tap") { changed(before, eyes.texts(CHROME)) }
            }
        } else {
            skip(Part.ChromeTaps, why = "the page couldn't be read")
        }
        part(Part.ChromeTypes) {
            val before = eyes.texts(CHROME)
            val bar = eyes.nodes(CHROME).firstOrNull { it.viewIdResourceName?.endsWith("/url_bar") == true } ?: throw Off("no address bar")
            pressed(eyes, bar)
            val field = until(FIELD_MS, "the address bar didn't open") { eyes.nodes(CHROME).firstOrNull { it.isEditable && it.isFocused } }
            val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, TYPED) }
            if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) throw Off("the text was refused")
            until(FIELD_MS, "the text didn't arrive") { eyes.nodes(CHROME).firstOrNull { it.isEditable && TYPED in it.text?.toString().orEmpty() } }
            val byEnter = field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            val how =
                runCatching { until(ENTER_MS, "") { changed(before, eyes.texts(CHROME))?.takeIf { eyes.nodes(CHROME).none { n -> n.isEditable && n.isFocused } } } }.map { "enter by accessibility ($byEnter)" }.getOrElse {
                    shell(link, "input -d ${eyes.on} keyevent KEYCODE_ENTER")
                    until(PAGE_MS, "typed, but enter did nothing") { changed(before, eyes.texts(CHROME))?.takeIf { eyes.nodes(CHROME).none { n -> n.isEditable && n.isFocused } } }
                    "enter by shell"
                }
            delay(SETTLE_MS)
            how
        }
    }

    private suspend fun pageRead(eyes: HiddenEyes): String {
        val from = SystemClock.elapsedRealtime()
        var how = "as is"
        var saw = ""
        return until(PAGE_MS, "the page's words didn't come") {
            val waited = SystemClock.elapsedRealtime() - from
            if (waited > FORGET_MS) {
                how = "after forgetting what was read before"
                eyes.forget()
            } else if (waited > AGAIN_MS) {
                how = "after asking the page again"
                eyes.askPagesAgain(CHROME)
            }
            val sees = eyes.outline(CHROME)
            if (sees != saw) log("$waited ms, $how: $sees")
            saw = sees
            eyes.texts(CHROME).takeIf { t -> t.any { "Example Domain" in it } }?.let { "${it.size} texts, $how" }
        }
    }

    private suspend fun x(
        link: AdbLink,
        eyes: HiddenEyes,
        width: Int,
        height: Int,
    ) {
        val start = context.packageManager.getLaunchIntentForPackage(X)?.component ?: return skip(Part.XOpens, Part.XReads, Part.XScrolls, Part.XTaps, why = "no way to start it")
        val open = "am start -W --display ${eyes.on} -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${start.flattenToString()}"
        if (!part(Part.XOpens) { opened(link, eyes, X, open) }) return skip(Part.XReads, Part.XScrolls, Part.XTaps, why = "it didn't open there")
        part(Part.XReads) { until(PAGE_MS, "few words came") { eyes.texts(X).size.takeIf { it >= ENOUGH }?.let { "$it texts" } } }
        delay(SETTLE_MS)
        part(Part.XScrolls) {
            val before = eyes.texts(X)
            if (!eyes.swipeUp(width, height)) throw Off("the swipe was refused")
            until(FIELD_MS, "nothing moved") { changed(before, eyes.texts(X)) }
        }
        part(Part.XTaps) {
            val before = eyes.texts(X)
            val tab = eyes.nodes(X).filter { it.isVisibleToUser }.firstOrNull { n -> n.contentDescription?.let { SEARCH.containsMatchIn(it) } == true } ?: throw Off("no search tab")
            pressed(eyes, tab)
            until(PAGE_MS, "nothing changed after the tap") { changed(before, eyes.texts(X)) }
        }
        delay(SETTLE_MS)
    }

    private suspend fun pressed(
        eyes: HiddenEyes,
        n: AccessibilityNodeInfo,
    ) {
        val from = SystemClock.elapsedRealtime()
        val done = eyes.tap(n)
        log("tap $done in ${SystemClock.elapsedRealtime() - from} ms")
        if (!done) throw Off("the tap was refused")
    }

    private fun changed(
        before: Set<String>,
        after: Set<String>,
    ): String? {
        val new = (after - before).size
        val gone = (before - after).size
        return if (new >= 1 && new + gone >= 2) "$new new, $gone gone" else null
    }

    private suspend fun opened(
        link: AdbLink,
        eyes: HiddenEyes,
        pkg: String,
        command: String,
    ): String {
        launched += pkg
        val said = shell(link, command)
        log("am: ${said.replace('\n', '|')}")
        if ("Error" in said || "Exception" in said) throw Off(said.lines().firstOrNull { "Error" in it || "Exception" in it }.orEmpty().take(200))
        return until(OPEN_MS, "it's on ${where(eyes, pkg)}") { if (pkg in eyes.shown()) "on the hidden screen" else null }
    }

    private suspend fun takenOver(
        link: AdbLink,
        eyes: HiddenEyes,
        pkg: String,
    ): String {
        val tasks = shell(link, "dumpsys activity activities 2>/dev/null | grep -F '$pkg/'")
        val task = Regex(Regex.escape(pkg) + """/\S+ t(\d+)""").find(tasks)?.groupValues?.get(1) ?: throw Off("its task wasn't found")
        val said = shell(link, "am display move-stack $task ${Display.DEFAULT_DISPLAY} 2>&1")
        if (said.isNotEmpty()) log("move: ${said.take(300).replace('\n', '|')}")
        return until(OPEN_MS, "it stayed on the hidden screen") { if (pkg in eyes.shown(Display.DEFAULT_DISPLAY) && pkg !in eyes.shown()) "$pkg moved over" else null }
    }

    private fun where(
        eyes: HiddenEyes,
        pkg: String,
    ) = if (pkg in eyes.shown(Display.DEFAULT_DISPLAY)) "your screen instead" else "no screen that can be read"

    private suspend fun <T : Any> until(
        ms: Long,
        otherwise: String,
        look: () -> T?,
    ): T {
        val end = SystemClock.elapsedRealtime() + ms
        while (true) {
            withContext(Dispatchers.Default) { look() }?.let { return it }
            if (SystemClock.elapsedRealtime() > end) throw Off(otherwise)
            delay(STEP_MS)
        }
    }

    private fun installed(pkg: String) = runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    private inner class Watch(
        private val eyes: HiddenEyes,
    ) {
        private var looks = 0
        private val came = HashSet<String>()
        private var keyboards = 0
        private var had = eyes.keyboardOnYours()
        private var state = ""

        suspend fun go() {
            val already = eyes.shown(Display.DEFAULT_DISPLAY).toSet()
            while (true) {
                withContext(Dispatchers.Default) {
                    looks++
                    came += eyes.shown(Display.DEFAULT_DISPLAY).filter { it in launched && it !in already }
                    val at = "your screen ${if (power.isInteractive) "on" else "off"}, ${if (keyguard.isKeyguardLocked) "locked" else "unlocked"}"
                    if (at != state) log(at)
                    state = at
                    val has = eyes.keyboardOnYours()
                    if (has && !had) keyboards++
                    had = has
                }
                delay(WATCH_MS)
            }
        }

        fun verdict(): String {
            log("keyboard came up on your screen $keyboards times")
            if (came.isNotEmpty()) throw Off("${came.joinToString()} came to your screen")
            return "$looks looks, keyboard $keyboards"
        }
    }

    private companion object {
        const val TAG = "HiddenTest"
        const val CHROME = "com.android.chrome"
        const val X = "com.twitter.android"
        const val TYPED = "hello from omalauncher"
        const val KNOWN_MS = 4_000L
        const val LOOK_MS = 250L
        const val STEP_MS = 200L
        const val OPEN_MS = 10_000L
        const val PAGE_MS = 20_000L
        const val AGAIN_MS = 6_000L
        const val FORGET_MS = 12_000L
        const val FIELD_MS = 6_000L
        const val ENTER_MS = 4_000L
        const val SETTLE_MS = 2_500L
        const val FILM_MS = 700L
        const val WATCH_MS = 300L
        const val ENOUGH = 8
        val MORE = Regex("learn more|more information", RegexOption.IGNORE_CASE)
        val SEARCH = Regex("search|explore", RegexOption.IGNORE_CASE)
    }
}
