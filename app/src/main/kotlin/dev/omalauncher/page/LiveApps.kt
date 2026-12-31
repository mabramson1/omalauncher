package dev.omalauncher.page

import android.content.Context
import android.os.Build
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
import dev.omalauncher.hidden.HiddenDoor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    private val keepLog: (String) -> Unit,
) {
    private val prefs = prefs(context)
    private val notes = ArrayList<String>()
    private val screens = ArrayList<LiveScreen>()
    private val spare = LinkedHashMap<LiveScreen, Job>()
    private var made = 0

    var wanted by mutableStateOf(prefs.getBoolean(ON, false))
        private set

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

    init {
        door.holds = { wanted && helper != null }
        scope.launch {
            PageProvider.helper.collect {
                helper = it
                ready = it != null
                screens.forEach(LiveScreen::startsAgain)
                note(if (it != null) "the helper is here" else "no helper")
            }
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
    fun turnOff() {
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
        if (!wanted || helper != null || connection?.isActive == true) return
        if (triedAt != 0L && SystemClock.elapsedRealtime() - triedAt < TRY_AGAIN_MS) return
        connect(patient = false)
    }

    @MainThread
    fun homeGone() {
        atHome = false
        screens.forEach(LiveScreen::hide)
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
                    if (withTimeoutOrNull(COMES_BACK_MS) { PageProvider.helper.filterNotNull().first() } != null) return@launch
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
        private const val SPARE_MS = 10_000L
        private const val COMES_BACK_MS = 3_000L
        private const val HANDED_MS = 10_000L
        private const val SETUP_MS = 20 * 60_000L
        private const val TRY_AGAIN_MS = 60_000L

        private fun prefs(context: Context) = context.getSharedPreferences("live-page", Context.MODE_PRIVATE)

        fun wantedIn(context: Context) = prefs(context).getBoolean(ON, false)
    }
}
