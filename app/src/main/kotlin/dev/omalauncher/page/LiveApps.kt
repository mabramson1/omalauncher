package dev.omalauncher.page

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.annotation.AnyThread
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.BuildConfig
import dev.omalauncher.hidden.HiddenDoor
import dev.omalauncher.speed.boxesAtOnce
import dev.omalauncher.system.PowerSaver
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.LocalTime

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class LiveApps internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    internal val door: HiddenDoor,
    atHome: Boolean,
    private val busy: () -> Boolean,
    internal val looks: LiveLooks,
    private val keepLog: (String) -> Unit,
) {
    enum class Keeps { Always, OnHome }

    private val prefs = prefs(context)
    private val notes = ArrayList<String>()
    private val screens = ArrayList<LiveScreen>()
    private val spare = LinkedHashMap<LiveScreen, Job>()
    private var made = 0

    var wanted by mutableStateOf(prefs.getBoolean(ON, false))
        private set

    var keeps by mutableStateOf(Keeps.entries.firstOrNull { it.name == prefs.getString(KEEPS, null) } ?: Keeps.Always)
        private set

    private var resting = false

    private val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:live-apps").apply { setReferenceCounted(false) }

    private val rests =
        RestsAway(
            later = { ms, run ->
                awake.acquire(ms + AWAKE_LONGER_MS)
                val due =
                    scope.launch {
                        delay(ms)
                        run()
                    }
                val drop: () -> Unit = {
                    due.cancel()
                    if (awake.isHeld) awake.release()
                }
                drop
            },
            wanted = { wanted && keeps == Keeps.OnHome && !this.atHome },
            busy = busy,
            rest = ::rest,
        )

    var ready by mutableStateOf(false)
        private set

    var connecting by mutableStateOf(false)
        private set

    internal var need by mutableStateOf<HiddenDoor.Need?>(null)
        private set

    var trouble by mutableStateOf<String?>(null)
        private set

    var atHome by mutableStateOf(atHome)
        private set

    val typing by derivedStateOf { typingIn != null }

    internal var typingIn by mutableStateOf<LiveScreen?>(null)

    internal val places = OnePlace<LiveScreen>()

    private val moves = HashMap<String, Mutex>()

    internal fun moving(pkg: String): Mutex = moves.getOrPut(pkg) { Mutex() }

    internal var helper: IPageHelper? = null
        private set

    private var connection: Job? = null
    private var triedAt = 0L

    private val boxes =
        AwakeBoxes<LiveScreen>(
            most = { boxesAtOnce(LauncherStyle.tuned[Style.BOXES_LIVE], PowerSaver.hot) },
            idleAfter = { if (LauncherStyle.style[Style.BOX_IDLE] == "freeze") LauncherStyle.style[Style.BOX_IDLE_AFTER] * 60_000L else null },
        )

    internal var asleep by mutableStateOf(emptySet<LiveScreen>())
        private set

    private var nextNod: Job? = null

    @MainThread
    internal fun boxSeen(screen: LiveScreen) {
        boxes.inSight(screen, SystemClock.elapsedRealtime())
        nod()
    }

    @MainThread
    internal fun boxGone(screen: LiveScreen) {
        boxes.gone(screen)
        nod()
    }

    @MainThread
    internal fun boxTouched(screen: LiveScreen) {
        boxes.touched(screen, SystemClock.elapsedRealtime())
        nod()
    }

    @MainThread
    fun homeTouched() {
        boxes.homeTouched(SystemClock.elapsedRealtime())
    }

    private fun nod() {
        val now = SystemClock.elapsedRealtime()
        asleep = boxes.asleep(now)
        nextNod?.cancel()
        val next = boxes.nextAt(now) ?: return
        nextNod =
            scope.launch {
                delay(next - now)
                nod()
            }
    }

    init {
        scope.launch { snapshotFlow { LauncherStyle.tuned.let { listOf(it[Style.BOXES_LIVE], it[Style.BOX_IDLE], it[Style.BOX_IDLE_AFTER], PowerSaver.hot) } }.collect { nod() } }
        scope.launch { snapshotFlow { LauncherStyle.tuned[Style.BOX_RATE] }.drop(1).collect { screens.toList().forEach(LiveScreen::startsOver) } }
        door.holds = { wanted && helper != null }
        scope.launch {
            PageProvider.helper.collect {
                helper = it
                ready = it != null
                screens.forEach(LiveScreen::startsAgain)
                note(if (it != null) "the helper is here" else "no helper")
                it?.let(::compilesOnce)
                if (it != null) resting = false else if (resting && this@LiveApps.atHome && wanted) connect(patient = false)
            }
        }
    }

    private fun compilesOnce(h: IPageHelper) {
        if (prefs.getInt(COMPILED, 0) == BuildConfig.VERSION_CODE) return
        scope.launch {
            delay(PROFILE_INSTALLER_MS)
            val said = withContext(Dispatchers.IO) { runCatching { h.run(arrayOf("cmd", "package", "compile", "-m", "speed-profile", "-f", context.packageName)) }.getOrElse(Throwable::toString) }
            note("compiled this version's startup: ${said.trim()}")
            prefs.edit { putInt(COMPILED, BuildConfig.VERSION_CODE) }
        }
    }

    @AnyThread
    internal fun note(text: String) {
        Log.i(TAG, text)
        synchronized(notes) { notes += "${LocalTime.now().withNano(0)}  live page: $text" }
    }

    internal fun keepNotes() {
        val new = synchronized(notes) { notes.joinToString("\n").also { notes.clear() } }
        if (new.isNotEmpty()) keepLog(new)
    }

    @MainThread
    fun turnOn() {
        wanted = true
        prefs.edit { putBoolean(ON, true) }
        connect(patient = true)
    }

    @MainThread
    fun keep(how: Keeps) {
        keeps = how
        prefs.edit { putString(KEEPS, how.name) }
        if (atHome) rests.back() else rests.left()
    }

    @MainThread
    fun wirelessOff() {
        scope.launch { door.wirelessOff() }
    }

    @MainThread
    private fun rest() {
        connection?.cancel()
        resting = true
        val h = helper
        note("rests until you're home again")
        keepNotes()
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { h?.end() } }
            if (!atHome) door.wirelessOff()
            if (awake.isHeld) awake.release()
        }
    }

    @MainThread
    fun turnOff() {
        rests.back()
        wanted = false
        prefs.edit { putBoolean(ON, false) }
        connection?.cancel()
        need = null
        trouble = null
        val h = helper
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { h?.end() } }
            door.release()
        }
    }

    @MainThread
    fun homeShown() {
        atHome = true
        rests.back()
        if (!wanted || helper != null || connection?.isActive == true) return
        if (!resting && triedAt != 0L && SystemClock.elapsedRealtime() - triedAt < TRY_AGAIN_MS) return
        connect(patient = false)
    }

    @MainThread
    fun homeGone() {
        atHome = false
        screens.forEach(LiveScreen::hide)
        rests.left()
    }

    @MainThread
    internal fun screen(
        pkg: String?,
        keyboardInside: Boolean,
    ): LiveScreen {
        val left = spare.keys.firstOrNull { it.keyboardInside == keyboardInside && it.keeps == pkg }
        if (left != null) return left.also { spare.remove(it)?.cancel() }
        return LiveScreen(context, scope, this, made++, keyboardInside).also { screens += it }
    }

    @MainThread
    internal fun done(screen: LiveScreen) {
        spare.remove(screen)?.cancel()
        spare[screen] =
            scope.launch {
                delay(SPARE_MS)
                spare -= screen
                screens -= screen
                screen.close()
            }
    }

    internal fun displaysBut(screen: LiveScreen): List<Int> = screens.filter { it !== screen && it.display != Display.INVALID_DISPLAY }.map { it.display }

    @MainThread
    internal fun givesUp(pkg: String): Boolean = screens.toList().count { it.givesUp(pkg) } > 0

    private fun connect(patient: Boolean) {
        connection?.cancel()
        trouble = null
        connection =
            scope.launch {
                connecting = true
                try {
                    if (!resting && withTimeoutOrNull(COMES_BACK_MS) { PageProvider.helper.filterNotNull().first() } != null) return@launch
                    while (true) {
                        triedAt = SystemClock.elapsedRealtime()
                        try {
                            door.leave(PageHelper.command(context.applicationInfo.sourceDir, context.packageName, Process.myUid()), PageHelper.HELLO)
                            withTimeoutOrNull(HANDED_MS) { PageProvider.helper.filterNotNull().first() } ?: throw IOException("the helper started, but didn't report back")
                            need = null
                            return@launch
                        } catch (e: HiddenDoor.Shut) {
                            note("needs ${e.need}")
                            need = e.need
                            if (!patient) return@launch
                            withTimeoutOrNull(SETUP_MS) { door.wait(e.need) } ?: return@launch
                            need = null
                        }
                    }
                } catch (e: IOException) {
                    note("can't start: $e")
                    trouble = e.message
                } finally {
                    if (connection == null || connection === coroutineContext.job) connecting = false
                    keepNotes()
                }
            }
    }

    companion object {
        private const val TAG = "live-page"
        private const val ON = "on"
        private const val KEEPS = "keeps"
        private const val COMPILED = "compiled"
        private const val PROFILE_INSTALLER_MS = 20_000L
        private const val AWAKE_LONGER_MS = 10_000L
        private const val SPARE_MS = 10_000L
        private const val COMES_BACK_MS = 3_000L
        private const val HANDED_MS = 10_000L
        private const val SETUP_MS = 20 * 60_000L
        private const val TRY_AGAIN_MS = 60_000L

        private fun prefs(context: Context) = context.getSharedPreferences("live-page", Context.MODE_PRIVATE)

        fun wantedIn(context: Context) = prefs(context).getBoolean(ON, false)
    }
}
