package dev.omalauncher.hidden

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.BackgroundActivity
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import dev.omalauncher.Skydive
import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.skydive.Approvals
import dev.omalauncher.skydive.Errand
import dev.omalauncher.skydive.FastModel
import dev.omalauncher.skydive.Hands
import dev.omalauncher.skydive.Ongoing
import dev.omalauncher.skydive.Repeats
import dev.omalauncher.skydive.SHOT_EDGE
import dev.omalauncher.skydive.SkydiveLog
import dev.omalauncher.skydive.Watching
import dev.omalauncher.skydive.plainly
import dev.omalauncher.skydive.stillShot
import dev.omalauncher.skydive.told
import dev.omalauncher.skydive.untyped
import dev.omalauncher.system.ScreenAccess
import dev.omalauncher.system.ScreenApps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class Background internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val skydive: () -> Skydive,
    private val screenApps: ScreenApps,
    private val commandsFor: (() -> ScreenControl?, ScreenConsent) -> ScreenCommands,
    private val notesOf: (String) -> List<String>,
    private val taskSteps: (String) -> List<List<String>>?,
    private val lookUp: suspend (String) -> String,
    private val tells: (String) -> Unit,
) : Skydive.Behind {
    enum class Phase { Off, Setup, Starting, Working, Held, Asking, Done, Stuck }

    enum class Asks { YesNo, App, Words }

    class Question(
        val text: String,
        val asks: Asks,
    ) {
        val id = UUID.randomUUID().toString()
        val reply = CompletableDeferred<String?>()
    }

    private class Wish(
        val goal: String,
        val lately: String,
        val did: List<String>,
        val bring: Boolean,
    )

    private class Off(
        why: String,
    ) : Exception(why)

    var phase by mutableStateOf(Phase.Off)
        private set

    var goal by mutableStateOf("")
        private set

    var said by mutableStateOf("")
        private set

    var heldFor by mutableStateOf("")
        private set

    internal var need by mutableStateOf<HiddenDoor.Need?>(null)
        private set

    val steps = mutableStateListOf<String>()

    var question by mutableStateOf<Question?>(null)
        private set

    private val wishes = mutableStateListOf<Wish>()

    val more get() = wishes.size

    val working get() = phase !in RESTS

    private val log = SkydiveLog(SystemClock::uptimeMillis)
    internal val door = HiddenDoor(context) { line -> scope.launch { log.add(line) } }
    private val news = BackgroundNews(context, this).also { it.clearUnfinished() }
    private val fast = FastModel({ skydive().keyForErrands() })
    private val approvals = Approvals(SystemClock::uptimeMillis)
    private val power = context.getSystemService(PowerManager::class.java)
    private val awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:background").apply { setReferenceCounted(false) }

    private var job: Job? = null
    private var resting: Job? = null
    private var place by mutableStateOf<Place?>(null)
    private var helper: HiddenHelper? = null

    @Volatile private var control: ScreenControl? = null

    private var access: ScreenAccess? = null

    @Volatile private var lastActed = 0L
    private var beganAt = 0L

    val hasScreen get() = place != null

    override val ready get() = ScreenAgent.on && door.opensByItself

    var watched by mutableStateOf(false)
        private set

    private val consent =
        object : ScreenConsent {
            override suspend fun ask(app: ScreenApp): ScreenAnswer {
                if (granted(app)) return ScreenAnswer.Yes
                val said = withContext(Dispatchers.Main) { ask(Question(context.getString(R.string.background_ask_app, app.label), Asks.App)) }
                return when (said) {
                    YES, ALWAYS -> ScreenAnswer.Yes.also {
                        approvals.yesToApp(app.label)
                        screenApps.allow(app, forever = said == ALWAYS)
                    }
                    NO -> ScreenAnswer.No
                    else -> ScreenAnswer.Unanswered
                }
            }

            override fun granted(app: ScreenApp) = skydive().anyApp || approvals.coversApp(app.label) || screenApps.granted(app)
        }

    private val commands by lazy { commandsFor({ control }, consent) }

    private val hands by lazy { Hands({ commands }, { control }, { _, _ -> throw IOException("it asks by itself") }, notesOf, { pkg -> if (skydive().isGame(pkg)) GAME else null }, taskSteps, covers = approvals::covers) }

    @MainThread
    override fun begin(
        goal: String,
        lately: String,
        did: List<String>,
        bring: Boolean,
    ): Boolean {
        if (working && SystemClock.uptimeMillis() - beganAt < SAME_MS) return false
        val wish = Wish(goal.trim(), lately, did, bring)
        if (working) {
            wishes += wish
            news.running()
        } else {
            run(wish)
        }
        return true
    }

    @MainThread
    private fun run(wish: Wish) {
        resting?.cancel()
        news.away()
        beganAt = SystemClock.uptimeMillis()
        goal = wish.goal
        said = ""
        steps.clear()
        steps += wish.did
        question = null
        watched = Watching.read(wish.goal) != null
        log.start("in the background: ${wish.goal}")
        approvals.begin()
        approvals.requested(wish.goal, fresh = true)
        hands.reset()
        phase = Phase.Starting
        BackgroundService.start(context)
        job =
            scope.launch {
                awake.acquire(LONGEST_MS)
                try {
                    if (!skydive().canSpend) throw Off(context.getString(R.string.skydive_over_limit, skydive().limit))
                    val here = screen()
                    if (wish.bring) bring(here)
                    work(wish)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ensureActive()
                    if (e !is Off) Log.w(TAG, "the background task failed", e)
                    finish(Phase.Stuck, e.message ?: e.javaClass.simpleName)
                } finally {
                    if (job == null || job === coroutineContext.job) awake.release()
                }
            }
    }

    private suspend fun work(wish: Wish) {
        var goal = wish.goal
        var did = wish.did
        val until = SystemClock.uptimeMillis() + WATCH_MS
        var rounds = 0
        while (true) {
            phase = Phase.Working
            news.running()
            val errand = errand()
            val end =
                try {
                    errand.run(goal, wish.lately, before = did)
                } finally {
                    skydive().spentElsewhere(fast.takeSpent(), fast.takeSearches())
                }
            did = did + errand.did
            log.add("ended (${end.how}): ${end.said}")
            when {
                end.how == Errand.How.Done -> return finish(Phase.Done, end.said.ifBlank { context.getString(R.string.background_done) })
                end.how == Errand.How.Declined -> return finish(Phase.Done, context.getString(R.string.skydive_quick_wont))
                end.how == Errand.How.Asks && end.waitsFor == null -> {
                    val answer = ask(Question(end.said, Asks.Words))?.trim()
                    if (answer.isNullOrEmpty()) return finish(Phase.Stuck, context.getString(R.string.background_unanswered, end.said))
                    approvals.requested(answer, fresh = false)
                    approvals.answered(answer, end.said)
                    goal = "$goal\n(You asked: \"${end.said}\" The user answered: \"$answer\")"
                }
                end.keeps != null -> {
                    watched = true
                    val ended = watch(end.keeps, until - SystemClock.uptimeMillis(), leastMs = minOf(WATCH_LEAST_MS * (1 + rounds / WATCH_SLOWER), WATCH_SLOWEST_MS))
                    if (ended == Ongoing.Ended.Enough || ++rounds > WATCH_ROUNDS) return finish(Phase.Stuck, context.getString(R.string.background_watched_enough))
                    did = did.filterNot { it.startsWith(WATCHED) } + watchedFor(end.keeps, ended)
                }
                end.how == Errand.How.Asks -> return finish(Phase.Stuck, context.getString(R.string.background_unanswered, end.waitsFor))
                else -> return finish(Phase.Stuck, end.said)
            }
        }
    }

    private suspend fun watch(
        what: Ongoing,
        mostMs: Long,
        leastMs: Long,
    ): Ongoing.Ended {
        awake.acquire(LONGEST_MS)
        log.add("watches: ${what.told}")
        steps += context.getString(R.string.background_watching)
        news.running()
        return Repeats(
            step = { words -> withContext(Dispatchers.Default) { hands.again(words) } },
            shows = { text -> withContext(Dispatchers.Default) { hands.says(text) } },
            looks = { withContext(Dispatchers.Default) { hands.words() } },
            now = SystemClock::uptimeMillis,
        ).run(what, mostMs, leastMs).also { log.add("watched, and ended: $it") }
    }

    private fun watchedFor(
        what: Ongoing,
        ended: Ongoing.Ended,
    ) = "$WATCHED ${what.told}: " +
        when (ended) {
            is Ongoing.Ended.Shown -> "\"${ended.text}\" shows now)"
            is Ongoing.Ended.Asks -> "up to \"${ended.label}\", which needs the user's yes: the phone asks when you tap it)"
            is Ongoing.Ended.Over -> "that stopped working: ${ended.why})"
            else -> "what the screen says has changed)"
        }

    private fun errand() =
        Errand(
            hands,
            think = { request ->
                if (!skydive().canSpend) throw FastModel.Refused(0, context.getString(R.string.skydive_over_limit, skydive().limit))
                fast.start(scope, request)
            },
            allowed = ::allowed,
            picture = { numbers -> control?.stillShot(numbers) { lastActed } },
            inTurn = { step -> withContext(Dispatchers.Default) { step() } },
            log =
                object : Errand.Log {
                    override fun decided(
                        ms: Long,
                        by: String,
                    ) = log.decided(ms, by)

                    override fun did(step: String) {
                        lastActed = SystemClock.uptimeMillis()
                        log.did(untyped(step))
                        if (access?.reader?.pagesUnread == true) log.add("a web page is open that can't be read, so it goes by the picture")
                        scope.launch {
                            steps += plainly(step)
                            news.running()
                        }
                    }

                    override fun note(text: String) = log.add(untyped(text))
                },
            game = { v -> v != null && skydive().isGame(v.app.pkg) },
            hidden = true,
            peek = { control?.look(SHOT_EDGE, again = false) },
            lookUp = lookUp,
            search = { question -> fast.search(scope, question) },
        )

    private suspend fun allowed(label: String): Boolean? {
        if (approvals.covers(label)) return true
        val about = hands.concern(label)?.let(context::told)
        val said = withContext(Dispatchers.Main) { ask(Question(context.getString(R.string.skydive_quick_ask, about ?: "\"$label\""), Asks.YesNo)) }
        log.add(if (said == YES) "allowed: $label" else if (said == null) "no answer about: $label" else "not allowed: $label")
        if (said == YES && Approvals.kindOf(label) !in EACH_TIME) approvals.yes(label)
        return said?.let { it == YES }
    }

    @MainThread
    private suspend fun ask(q: Question): String? {
        val before = phase
        question = q
        phase = Phase.Asking
        log.add("asks: ${q.text}")
        news.asks(q)
        skydive().hears("(The background task \"$goal\" needs the user: ${q.text} Tell them in a few words that it's waiting in their notifications; you can't answer for them.)")
        try {
            return withTimeoutOrNull(ASK_MS) { q.reply.await() }
        } finally {
            if (question === q) {
                question = null
                phase = before
                news.answered()
                news.running()
            }
        }
    }

    @MainThread
    fun answer(
        said: String,
        to: String?,
    ) {
        question?.takeIf { it.id == to }?.reply?.complete(said)
    }

    @MainThread
    fun entered(code: String) = door.entered(code)

    private suspend fun screen(): Place {
        place?.takeIf { it.alive }?.let { return it }
        forgetScreen()
        if (!ScreenAgent.on) throw Off(context.getString(R.string.background_needs_access))
        val open = opened()
        helper = open
        @Suppress("DEPRECATION")
        val size = Point().also { context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it) }
        val (width, height) = minOf(size.x, size.y) to maxOf(size.x, size.y)
        val (id, how) = withContext(Dispatchers.IO) { open.screen(width, height, context.resources.displayMetrics.densityDpi) }
        log.add("hidden screen $id, ${width}x$height, $how")
        val made = Place(open, id, width, height, ::whileTheirs) { log.add(it) }
        val eyes = ScreenAgent.elsewhere(made) ?: throw Off(context.getString(R.string.background_needs_access))
        val names = appNames()
        access = eyes
        control = OnHidden(eyes, made) { names }
        place = made
        return made
    }

    private suspend fun opened(): HiddenHelper {
        while (true) {
            try {
                return door.open().also { need = null }
            } catch (e: HiddenDoor.Shut) {
                log.add("needs ${e.need}")
                need = e.need
                phase = Phase.Setup
                show()
                news.running()
                withTimeoutOrNull(SETUP_MS) { door.wait(e.need) } ?: throw Off(context.getString(R.string.background_not_set_up))
                phase = Phase.Starting
                need = null
                news.running()
            }
        }
    }

    private fun appNames(): List<String> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.ResolveInfoFlags.of(0)).map { it.loadLabel(pm).toString() }.distinct().sorted()
    }

    private fun theirs(): ScreenApp? = ScreenAgent.control?.takeUnless { it.locked() }?.front()

    private suspend fun whileTheirs(pkg: String): String? {
        val app = theirs()?.takeIf { it.pkg == pkg } ?: return null
        withContext(Dispatchers.Main) {
            heldFor = app.label
            phase = Phase.Held
            log.add("waits: the user has ${app.label} open")
            news.running()
        }
        try {
            withTimeoutOrNull(HELD_MS) { while (theirs()?.pkg == pkg) delay(HELD_STEP_MS) } ?: return "the user has ${app.label} open on their own screen and keeps using it, so it can't be used here now"
            return null
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                if (phase == Phase.Held) phase = Phase.Working
                news.running()
            }
        }
    }

    private suspend fun bring(to: Place) {
        val app = theirs()?.takeIf { it.pkg != context.packageName } ?: return
        log.add(if (to.move(app.pkg, to.id)) "took ${app.label} along" else "couldn't take ${app.label} along")
    }

    @MainThread
    private fun finish(
        how: Phase,
        text: String,
    ) {
        said = text
        phase = how
        news.finished()
        if (watched) tells(text)
        skydive().hears(if (how == Phase.Done) "(The background task \"$goal\" is done: $text Tell the user in one short sentence.)" else "(The background task \"$goal\" got stuck: $text Tell the user in one short sentence.)")
        skydive().addToLog(log.text())
        next()
    }

    @MainThread
    private fun next() {
        val wish = wishes.removeFirstOrNull()
        if (wish != null) {
            scope.launch { run(wish) }
            return
        }
        BackgroundService.stop()
        rest()
    }

    @MainThread
    private fun rest() {
        resting?.cancel()
        resting =
            scope.launch {
                delay(SHOWN_MS)
                closeScreen()
                delay(OPEN_MS)
                helper = null
                door.close()
            }
    }

    private fun forgetScreen() {
        ScreenAgent.leaveElsewhere()
        place = null
        control = null
        access = null
    }

    private suspend fun closeScreen() {
        if (place == null) return
        forgetScreen()
        withContext(Dispatchers.IO) { runCatching { helper?.closeScreen() } }
    }

    @MainThread
    override fun stop(): Boolean {
        val was = working
        wishes.clear()
        job?.cancel()
        job = null
        question = null
        phase = Phase.Off
        if (was) {
            log.add("stopped")
            skydive().addToLog(log.text())
        }
        news.away()
        BackgroundService.stop()
        resting?.cancel()
        resting =
            scope.launch {
                closeScreen()
                delay(OPEN_MS)
                helper = null
                door.close()
            }
        return was
    }

    @MainThread
    fun takeOver() {
        val here = place ?: return
        val app = control?.front()?.pkg?.takeIf { it.isNotEmpty() }
        log.add("the user took over")
        wishes.clear()
        job?.cancel()
        scope.launch {
            if (app != null && !here.move(app, Display.DEFAULT_DISPLAY)) log.add("couldn't move $app over")
            stop()
        }
    }

    @MainThread
    fun holds(pkg: String): Boolean = control?.front()?.pkg == pkg

    @MainThread
    override fun show() {
        runCatching { context.startActivity(Intent(context, BackgroundActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Log.w(TAG, "can't show the background screen", it) }
    }

    internal fun notification() = news.going()

    suspend fun glimpse(): Bitmap? = place?.let { p -> withContext(Dispatchers.IO) { runCatching { p.picture(LIVE_EDGE) }.getOrNull() } }

    @MainThread
    fun setUp() {
        if (working) return
        job =
            scope.launch {
                phase = Phase.Setup
                log.start("setting up the background screen")
                try {
                    opened()
                    phase = Phase.Off
                    rest()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    said = e.message ?: e.javaClass.simpleName
                    phase = Phase.Stuck
                }
                skydive().addToLog(log.text())
            }
    }

    companion object {
        private const val TAG = "background"
        const val YES = "yes"
        const val ALWAYS = "always"
        const val NO = "no"
        private val EACH_TIME = setOf(Approvals.Kind.Pay, Approvals.Kind.Delete)
        private val RESTS = setOf(Phase.Off, Phase.Done, Phase.Stuck)
        private const val GAME = "It's a game: play it move by move."
        private const val SAME_MS = 12_000L
        private const val LONGEST_MS = 60 * 60_000L
        private const val ASK_MS = 20 * 60_000L
        private const val SETUP_MS = 20 * 60_000L
        private const val HELD_MS = 10 * 60_000L
        private const val HELD_STEP_MS = 700L
        private const val SHOWN_MS = 5 * 60_000L
        private const val OPEN_MS = 30 * 60_000L
        private const val LIVE_EDGE = 1100
        private const val WATCHED = "(watched, with"
        private const val WATCH_MS = 2 * 60 * 60_000L
        private const val WATCH_LEAST_MS = 30_000L
        private const val WATCH_SLOWEST_MS = 3 * 60_000L
        private const val WATCH_SLOWER = 10
        private const val WATCH_ROUNDS = 60
    }
}
