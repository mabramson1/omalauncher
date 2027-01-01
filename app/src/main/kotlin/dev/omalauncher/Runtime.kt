package dev.omalauncher

import dev.omalauncher.speed.Compiler
import dev.omalauncher.speed.SpeedCheck
import dev.omalauncher.system.PowerSaver
import dev.omalauncher.speed.Tuned
import dev.omalauncher.speed.HeavyWork
import dev.omalauncher.speed.Boost
import dev.omalauncher.widgets.render.TileApp
import dev.omalauncher.ui.home.EmbeddedApp
import dev.omalauncher.system.ChildLimit
import dev.omalauncher.system.postNotification
import dev.omalauncher.ui.home.WatchTile
import dev.omalauncher.ui.home.homePageIn
import dev.omalauncher.widgets.lang.LIVE_BACKGROUND
import kotlin.system.exitProcess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import dev.omalauncher.widgets.lang.OwlKind
import dev.omalauncher.apps.AppHit
import dev.omalauncher.page.LiveApps
import dev.omalauncher.page.LiveLooks
import dev.omalauncher.page.Mirror
import dev.omalauncher.linux.launcherBinds
import dev.omalauncher.ui.WaylandKeys
import android.app.ActivityManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.AudioManager
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.edit
import androidx.core.net.toUri
import dev.omalauncher.apps.AndroidAppCatalog
import dev.omalauncher.apps.AppUsage
import dev.omalauncher.apps.androidAppKey
import dev.omalauncher.apps.androidShortcutKey
import dev.omalauncher.linux.LauncherCommands
import dev.omalauncher.linux.PhoneCommands
import dev.omalauncher.voice.Quick
import dev.omalauncher.voice.Route
import dev.omalauncher.linux.AndroidCommands
import dev.omalauncher.linux.AGENTS
import dev.omalauncher.linux.ScreenStep
import dev.omalauncher.voice.VideoFeed
import dev.omalauncher.linux.Agent
import dev.omalauncher.linux.AgentStore
import dev.omalauncher.linux.AppRemoval
import dev.omalauncher.linux.AudioBridge
import dev.omalauncher.linux.Bootstrap
import dev.omalauncher.linux.EDIT_COMMAND
import dev.omalauncher.linux.FILES_COMMAND
import dev.omalauncher.linux.OMATERMINAL_COMMAND
import dev.omalauncher.linux.TERMINAL_COMMAND
import dev.omalauncher.linux.VOICE_COMMAND
import dev.omalauncher.linux.agentInvocation
import dev.omalauncher.linux.Gpu
import dev.omalauncher.linux.LinuxApp
import dev.omalauncher.linux.LinuxAppList
import dev.omalauncher.linux.LinuxDns
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.linux.MissingApp
import dev.omalauncher.linux.MissingApps
import dev.omalauncher.linux.OpenBridge
import dev.omalauncher.linux.PhoneBridge
import dev.omalauncher.linux.ScreenConsent
import dev.omalauncher.linux.ScreenAnswer
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.screenPrompt
import dev.omalauncher.linux.ScreenTasks
import dev.omalauncher.system.ScreenApps
import dev.omalauncher.system.StartedActivities
import dev.omalauncher.linux.ComputerLink
import dev.omalauncher.linux.DeviceSync
import dev.omalauncher.linux.LauncherFont
import dev.omalauncher.linux.guestSymbolFont
import dev.omalauncher.linux.LinuxAppCatalog
import dev.omalauncher.linux.McpSetup
import dev.omalauncher.linux.Pacman
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.SessionBus
import dev.omalauncher.linux.SystemUpdates
import dev.omalauncher.linux.TerminalFont
import dev.omalauncher.linux.bundledIcons
import dev.omalauncher.linux.defaultApps
import dev.omalauncher.linux.matches
import dev.omalauncher.linux.rootFlags
import dev.omalauncher.linux.run
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.storage.PhoneFolders
import dev.omalauncher.reading.PictureReader
import dev.omalauncher.skydive.LookUp
import dev.omalauncher.skydive.Routes
import dev.omalauncher.system.BackgroundAgents
import dev.omalauncher.system.BrowserLink
import dev.omalauncher.system.LiveUpdates
import dev.omalauncher.system.Bell
import dev.omalauncher.system.Headphones
import dev.omalauncher.system.HeadsetMicrophone
import dev.omalauncher.system.QuickPhone
import dev.omalauncher.system.ReadAloud
import dev.omalauncher.system.Routines
import dev.omalauncher.terminal.TerminalLibrary
import dev.omalauncher.theme.PresetSwitch
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.theme.ThemeStore
import dev.omalauncher.theme.WallpaperFile
import dev.omalauncher.theme.wallpaperProblems
import dev.omalauncher.ui.KeyboardBridge
import dev.omalauncher.ui.Landing
import dev.omalauncher.voice.Mics
import dev.omalauncher.voice.Speaker
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.VoiceSession
import dev.omalauncher.ui.home.TerminalTiles
import dev.omalauncher.ui.terminal.FontFilesCache
import dev.omalauncher.ui.terminal.TerminalWindows
import dev.omalauncher.ui.WindowManager
import dev.omalauncher.ui.home.Gestures
import dev.omalauncher.ui.home.findApp
import dev.omalauncher.linux.PhiScrub
import dev.omalauncher.linux.agentPrompt
import dev.omalauncher.ui.ShortcutLooks
import dev.omalauncher.upgrade.Provisioner
import dev.omalauncher.upgrade.appStamp
import dev.omalauncher.wayland.AndroidClipboard
import dev.omalauncher.linux.GuestImages
import dev.omalauncher.linux.GuestServices
import dev.omalauncher.linux.LinuxSession
import dev.omalauncher.wayland.OutputInfo
import dev.omalauncher.wayland.WaylandServer
import dev.omalauncher.wayland.XdgToplevel
import dev.omalauncher.widgets.Shortcut
import dev.omalauncher.widgets.SmartStacks
import dev.omalauncher.widgets.WidgetEngine
import dev.omalauncher.widgets.WidgetSpec
import dev.omalauncher.widgets.app
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.render.ShaderGuard
import dev.omalauncher.widgets.market.StoreLink
import dev.omalauncher.widgets.runtime.Dictation
import dev.omalauncher.widgets.runtime.PhoneLocation
import dev.omalauncher.widgets.runtime.StepCounter
import dev.omalauncher.widgets.runtime.PhoneCalendar
import dev.omalauncher.widgets.runtime.ownSources
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import dev.omalauncher.graphics.PixelIcons
import dev.omalauncher.graphics.pixelTile
import dev.omalauncher.apps.appOf
import dev.omalauncher.backup.Backup
import dev.omalauncher.theme.LauncherStyle
import android.os.SystemClock
import android.os.Build
import dev.omalauncher.hidden.Background
import androidx.compose.runtime.mutableLongStateOf
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.voice.Lead
import dev.omalauncher.voice.Tail
import dev.omalauncher.voice.Orb
import dev.omalauncher.linux.ScreenNotes

class Runtime(
    private val context: Context,
    private val activities: StartedActivities,
) {
    val proot = Proot(context, launcherBinds(context))
    val wm = WindowManager()
    val server = WaylandServer(proot.waylandSocket.path, wm).also { wm.server = it }
    private val guestImages = GuestImages(context, File(proot.tmpDir, "clipboard"), proot::guestPath)
    val keyboard = KeyboardBridge(WaylandKeys(wm), guestImages)
    val terminals = TerminalTiles(this)
    val style = StyleStore(context)
    val terminalFont = TerminalFont(proot, style)
    val launcherFont = LauncherFont(proot, style, context.resources).also { it.restore() }
    val gestures = Gestures(context, style) { appOf(this, it)?.spoken ?: findApp(it)?.label }
    val linuxApps = LinuxAppCatalog(context, proot)
    val androidApps = AndroidAppCatalog(context).also { it.comesOver = ::comesFromBehind }
    val usage = AppUsage(context)
    val themes = ThemeStore(context, proot, style, isLinux = { linux.running }, onConfigChanged = ::syncGuest)
    private val audio = AudioBridge(proot)
    private val sessionBus = SessionBus(proot)
    private val openBridge =
        OpenBridge(
            context,
            proot,
            onOpenFiles = ::openFiles,
            onOpenVoice = ::openVoice,
            onOpenTerminal = { scope.launch { openOmaterminal() } },
            onEdit = ::edit,
        )
    val agents = AgentStore(proot, text = { id, arg -> context.getString(id, arg) }, onChanged = ::syncGuest)
    val pacman = Pacman(context, proot)
    val widgets = WidgetEngine(context, proot, this)
    val missingApps = MissingApps(LinuxAppList(context.filesDir), pacman) { widgets.missing.values.flatten() }

    internal val shaderGuard by lazy { ShaderGuard.of(context) }

    val dictation = Dictation(context)

    val location = PhoneLocation(context)

    val calendar = PhoneCalendar(context)

    val steps = StepCounter(context)

    val phoneFolders = PhoneFolders(context)

    val backup by lazy { Backup(context, proot, pacman) }

    /** `omalauncher` in the guest; `phone` is its old name. */
    val screenApps by lazy { ScreenApps(context) }

    private val screenCommands: ScreenCommands by lazy {
        ScreenCommands(ScreenAgent.declared(context), { ScreenAgent.control }, screenApps, save = { path, png ->
            proot.guestFile(path)?.takeIf { it.parentFile?.isDirectory == true }?.let { file ->
                runCatching { file.writeBytes(png) }.getOrNull()?.let { proot.guestFs.normalize(path) }
            }
        }, tasks = screenTasks, waitForUser = { voice.orb(Orb.Wait) }, waiting = ::showWaiting, used = { screenUsedAt = SystemClock.uptimeMillis() }, notes = screenNotes, useNotes = { voice.orb(Orb.Notes) }, doing = { step -> scope.launch { screenStep = step to System.currentTimeMillis() } }, useGame = { voice.orb(Orb.Game) }, useUndo = { voice.orb(Orb.Undo) }, held = { screenHeld || voice.woken != null || Speech.listeningAnywhere })
    }

    var screenUsedAt by mutableLongStateOf(0L)
        private set

    private var screenStep by mutableStateOf<Pair<ScreenStep, Long>?>(null)

    var screenHeld by mutableStateOf(false)
        private set

    fun holdScreen(on: Boolean) {
        screenHeld = on
    }

    private fun stepText(step: ScreenStep): String? =
        when (step.word) {
            "open" -> step.target?.let { context.getString(R.string.live_step_open, it) }
            "tap", "hold" -> step.target?.let { context.getString(R.string.live_step_tap, it) } ?: context.getString(R.string.live_step_tap_spot)
            "type", "fill" -> step.target?.let { context.getString(R.string.live_step_type, it) }
            "scroll", "swipe", "drag" -> context.getString(R.string.live_step_scroll)
            else -> null
        }

    private val skydiveConsent =
        object : ScreenConsent {
            override suspend fun ask(app: ScreenApp): ScreenAnswer {
                if (granted(app)) return ScreenAnswer.Yes
                val card = ScreenApps.Ask(app)
                return skydive.askFor(app.label, { yes -> card.reply.complete(if (yes) ScreenApps.Reply.Allow else ScreenApps.Reply.No) }) { screenApps.ask(app, card) }
            }

            override fun granted(app: ScreenApp) = skydive.mayUse(app.label) || screenApps.granted(app)
        }

    private val skydiveCommands: ScreenCommands by lazy {
        ScreenCommands(ScreenAgent.declared(context), { ScreenAgent.control }, skydiveConsent, save = { _, _ -> null }, tasks = screenTasks, swift = true, used = { screenUsedAt = SystemClock.uptimeMillis() }, notes = screenNotes, useNotes = { voice.orb(Orb.Notes) }, useGame = { voice.orb(Orb.Game) }, useUndo = { voice.orb(Orb.Undo) })
    }

    private val skydiveAloud =
        object : Skydive.Aloud {
            override val speaking get() = speaker.speaking

            override fun say(text: String) = speaker.speak(text)

            override fun hush() = speaker.stop()

            override fun inTalk(on: Boolean) {
                speaker.usage = if (on) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT
            }
        }

    private val skydiveHolder: Lazy<Skydive> =
        lazy {
            Skydive(
                context,
                scope,
                { skydiveCommands },
                { pkg -> if (voice.orb(Orb.Notes)) screenNotes.of(pkg) else emptyList() },
                { screenTasks.names() },
                screenTasks::steps,
                routes,
                { voice.agent != null },
                ::passToOma,
                aloud = skydiveAloud,
                typedBack = ::takeTypedBack,
                done = { voice.learnsWhatWasDone(it) },
                behind = { background },
                lowEnergy = { voice.orb(Orb.LowEnergy) },
                lookUp = ownThings::look,
                mics = mics,
            ) { quickPhone.does(it) }
        }

    private val ownThings by lazy {
        LookUp(ownSources(calendar, widgets.services.notifications, widgets.services.sms), scrub = { if (style.style[Style.SCRUB_PHI]) PhiScrub.scrub(it).text else it })
    }

    private val backgroundHolder: Lazy<Background?> =
        lazy {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !ScreenAgent.declared(context)) return@lazy null
            Background(
                context,
                scope,
                { skydive },
                screenApps,
                { control, consent ->
                    ScreenCommands(true, control, consent, save = { _, _ -> null }, tasks = screenTasks, swift = true, notes = screenNotes, useNotes = { voice.orb(Orb.Notes) }, useGame = { voice.orb(Orb.Game) }, patient = true)
                },
                { pkg -> if (voice.orb(Orb.Notes)) screenNotes.of(pkg) else emptyList() },
                screenTasks::steps,
                ownThings::look,
                ::tellsAloud,
            )
        }

    private fun tellsAloud(news: String) {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio.mode != AudioManager.MODE_NORMAL || skydiveHears) return
        if (headphones.inEars() || audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) speaker.speak(news)
    }

    val background: Background? by backgroundHolder

    private var live by mutableStateOf<LiveApps?>(null)

    private var homeShows = false

    internal val liveLooks by lazy { LiveLooks(File(context.cacheDir, "live-looks"), scope) }

    fun liveApps(): LiveApps? = live

    private val mirror by lazy { Mirror(scope) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) live?.helper else null } }

    internal fun mirrored(screen: Pair<Int, Int>): Bitmap? = if (live == null) null else mirror.picture(screen)

    @MainThread
    fun makeLiveApps(): LiveApps? {
        if (live == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) live = background?.let { LiveApps(context, scope, it.door, homeShows, busy = { compiler.working || skydiveHolder.isInitialized() && skydive.state != Skydive.State.Off }, liveLooks, compiler::helped) { log -> skydive.addToLog(log) } }
        return live
    }

    @MainThread
    fun homeShown() {
        homeShows = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        (live ?: if (LiveApps.wantedIn(context)) makeLiveApps() else null)?.homeShown()
    }

    @MainThread
    fun homeGone() {
        homeShows = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) live?.homeGone()
    }

    internal fun liveTile(
        app: String,
        keyboardInside: Boolean,
    ): TileApp? =
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> null
            app == LIVE_BACKGROUND -> WatchTile(this)
            else -> EmbeddedApp(this, app, keyboardInside)
        }

    internal fun addLiveApp(
        app: AppHit,
        kind: OwlKind,
        page: Int,
        added: (page: Int) -> Unit,
    ) {
        makeLiveApps()
        adding(added) { widgets.addLiveApp(app, kind, page) }
    }

    internal fun addWatchBox(
        page: Int,
        added: (page: Int) -> Unit,
    ) = adding(added) { widgets.addWatchBox(page) }

    internal fun addTaskButton(task: String) =
        adding({ Toast.makeText(context, R.string.task_button_added, Toast.LENGTH_LONG).show() }) { widgets.addTaskButton(task, homePageIn(widgets.pages, LauncherStyle.homePage)) }

    private fun adding(
        added: (page: Int) -> Unit,
        add: suspend () -> Int,
    ) {
        scope.launch {
            val on = add()
            withTimeoutOrNull(ADDED_MS) { snapshotFlow { on in widgets.pages }.first { it } } ?: return@launch
            added(on)
        }
    }

    internal fun openFaded(hit: AppHit.Android) {
        usage.record(hit.key)
        androidApps.openFaded(hit.app)
    }

    private fun comesFromBehind(pkg: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (live?.givesUp(pkg) == true) return true
        val hidden = backgroundHolder.takeIf { it.isInitialized() }?.value?.takeIf { it.holds(pkg) } ?: return false
        hidden.takeOver()
        return true
    }

    val bell by lazy { Bell(context) }

    val headphones: Headphones by lazy { Headphones(context) { voice.headphones } }

    internal val mics = Mics({ voice.microphone }, { headphones.inEars() }, SystemClock::uptimeMillis)

    val readAloud: ReadAloud by lazy { ReadAloud(context, scope, { voice }, speaker, headphones, { widgets.services.notifications }) { skydiveHolder.isInitialized() && skydive.state != Skydive.State.Off } }

    internal val quickPhone by lazy { QuickPhone(context, { widgets.services }, { androidApps }, usage, calendar, { bell }, ::useLowEnergy) { way -> screenCommands.run(listOf("scroll", way)).text.startsWith("ok") } }

    val skydive: Skydive by skydiveHolder

    internal val compiler by lazy {
        Compiler(
            context,
            scope,
            afterUpdates = { style.style[Style.COMPILE_UPDATES] },
            idle = { (!skydiveHolder.isInitialized() || skydive.state == Skydive.State.Off) && (!voiceSession.isInitialized() || voice.phase == VoiceSession.Phase.Off && !voice.busy) },
        ) {
            withContext(Dispatchers.IO) { proot.killAll() }
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            exitProcess(0)
        }
    }

    internal val speed by lazy { SpeedCheck(context, scope, ::readingFile, childLimit, compiler, backToSettings = { openSettings(SettingsPage.Performance) }) }

    internal val words by lazy { PictureReader(::readingFile, scope, threads = { Tuned.threads(context, HeavyWork.Reading) }, boost = { if (Tuned.boosts(context) && !PowerSaver.hot) Boost.of(context, it) else null }) }

    private fun readingFile(name: String): ByteArray = context.assets.open("reading/$name").use { it.readBytes() }

    fun startSkydive(first: String? = null): Boolean = goLive(first, null)

    internal val skydiveHears get() = skydiveHolder.isInitialized() && skydive.hears

    private var typedInVoice = false

    fun typedGoesLive(text: String): Boolean {
        if (!ScreenAgent.declared(context) || ScreenAgent.control == null || !voice.orb(Orb.Skydive) || !skydive.hasKey) return false
        if (skydive.answers == Skydive.Answers.Oma || skydive.state != Skydive.State.Off || voice.busy) return false
        return Route.typed(text, androidApps.apps.map { it.label })
    }

    var enterGoesLive by mutableStateOf(false)

    fun typedLive(text: String): Boolean = typedGoesLive(text) && skydive.does(text.trim()).also { if (it) typedInVoice = false }

    private fun typedToVoice(text: String): Boolean = ScreenAgent.control != null && skydive.does(text.trim()).also {
        if (!it) return@also
        typedInVoice = true
        voiceAside()
    }

    private fun takeTypedBack(left: Skydive.HandOver): Boolean {
        if (typedInVoice && voice.agent != null) {
            voice.takeOver(left)
            openVoice()
            return true
        }
        val agent = agents.default?.takeIf { bootstrap.state.value == LinuxState.Installed && !linux.stopped } ?: return false
        val done = left.did.takeIf { it.isNotEmpty() }?.let { "\n\n(Already done on the phone's screen for this: ${it.joinToString(", ")}. Look before doing any of it again.)" }.orEmpty()
        terminal("${agentInvocation(agent.bin, agentPrompt(left.asked + done))}; exec bash", agent.name, agent)
        return true
    }

    private fun quickSkydive(said: String): Boolean {
        if (!ScreenAgent.declared(context) || !skydive.hearsItself || !skydive.quickly(said)) return false
        voiceAside()
        return true
    }

    private fun soonSkydive(said: String) {
        if (!voiceInFront && ScreenAgent.declared(context) && skydive.hearsItself) skydive.foresee(said)
    }

    private fun goLive(
        first: String?,
        lead: Lead?,
    ): Boolean {
        if (!ScreenAgent.declared(context) || !skydive.begin(first, lead)) return false
        voiceAside()
        return true
    }

    private fun fastPath(said: String): String? {
        if (!ScreenAgent.declared(context)) return null
        val name = screenTasks.match(said) ?: return null
        runScreenTask(name)
        return name
    }

    private fun showWaiting(app: ScreenApp?) {
        if (app == null) return liveUpdates.clear(WAIT_LIVE)
        val back = context.packageManager.getLaunchIntentForPackage(app.pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = back?.let { PendingIntent.getActivity(context, WAIT_LIVE.hashCode(), it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        liveUpdates.show(WAIT_LIVE, context.getString(R.string.live_waiting, app.label), context.getString(R.string.live_waiting_text, app.label), chip = app.label, tap = tap, stop = stopAction())
    }

    val screenTasks by lazy { ScreenTasks(File(context.filesDir, "screen-tasks")) }

    val screenNotes by lazy { ScreenNotes(File(context.filesDir, "screen-notes")) }

    @Volatile private var taskJob: Job? = null

    internal val atWork get() = voice.busy || speaker.speaking || taskJob?.isActive == true || bell.ringing != null

    private fun stopScreen() {
        taskJob?.cancel()
        taskJob = null
        screenCommands.stop(forMs = STOP_LASTS_MS)
        screenHeld = false
        for (tag in listOf(WAIT_LIVE, TASK_LIVE)) liveUpdates.clear(tag)
    }

    private val skydiveFirst get() = voice.orb(Orb.Skydive) && skydive.hasKey && skydive.answers == Skydive.Answers.Skydive && !voice.busy && voice.approvals.isEmpty()

    @MainThread
    internal fun woken(lead: Lead) {
        if (skydiveHolder.isInitialized() && skydive.state != Skydive.State.Off) return lead.drop()
        if (skydiveFirst || (lead.live && voice.orb(Orb.Skydive) && skydive.hasKey)) {
            if (voice.busy) voice.stop()
            if (goLive(null, lead)) return
        }
        toOma(lead)
    }

    @MainThread
    private fun passToOma(left: Skydive.HandOver) {
        if (left.asked.isNotEmpty()) return voice.takeOver(left)
        voice.learnsFrom(left)
        toOma(Lead(Tail(0)) {})
    }

    @MainThread
    private fun toOma(lead: Lead) {
        voice.woken = lead
        voice.calledOver = VoiceActivity.front == null
        if (VoiceActivity.front == null && !ScreenAgent.listensHere()) if (voice.phase == VoiceSession.Phase.Off) openVoice() else backToVoice()
        scope.launch {
            delay(WOKEN_MS)
            if (voice.woken !== lead) return@launch
            voice.woken = null
            lead.drop()
        }
    }

    @MainThread
    fun useLowEnergy(on: Boolean) {
        voice.useOrb(Orb.LowEnergy, on)
        WakeWordService.sync(context)
    }

    fun stopEverything() {
        bell.hush()
        stopScreen()
        if (skydiveHolder.isInitialized()) skydive.stop()
        if (backgroundHolder.isInitialized() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) background?.stop()
        if (voiceSession.isInitialized()) voice.stop()
        for (tag in listOf(WAIT_LIVE, TASK_LIVE, VOICE_LIVE)) liveUpdates.clear(tag)
    }

    private fun stopAction(): Pair<String, PendingIntent> = context.getString(R.string.live_stop) to PendingIntent.getActivity(context, STOP_REQUEST, AskScreenActivity.stopping(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    internal val routes by lazy { Routes(File(File(context.filesDir, "skydive-routes"), "routes.json")) }

    internal fun taskNames(): List<String> = (screenTasks.names() + routes.alone().map { it.example }).distinct()

    internal fun taskSteps(name: String): Int = screenTasks.steps(name)?.size ?: routes.named(name)?.steps?.size ?: 0

    internal fun forgetTask(name: String) {
        if (!screenTasks.forget(name)) routes.named(name)?.let(routes::forget)
    }

    fun runScreenTask(name: String) {
        if (screenTasks.steps(name) == null) {
            val shown = routes.named(name)
            if (shown == null) Toast.makeText(context, context.getString(R.string.task_gone, name), Toast.LENGTH_LONG).show() else skydive.doNow(shown)
            return
        }
        taskJob?.cancel()
        screenCommands.goOn()
        taskJob = scope.launch {
            liveUpdates.show(TASK_LIVE, name, context.getString(R.string.live_task), chip = name, stop = stopAction())
            val answer = try {
                screenCommands.run(listOf("run", name))
            } finally {
                liveUpdates.clear(TASK_LIVE)
            }
            if (answer.text.startsWith("ok")) return@launch
            val why = answer.text.substringAfter(": ")
            val steps = screenTasks.steps(name).orEmpty().joinToString("\n") { "omalauncher screen " + it.joinToString(" ") { w -> if (' ' in w) "\"$w\"" else w } }
            val prompt =
                "The saved phone task \"$name\" didn't finish: $why\nIts steps were:\n$steps\n" +
                    "Finish it with omalauncher screen. If the app changed and the steps need to change, do the whole task from omalauncher screen open and then save it again with omalauncher screen save \"$name\"."
            voiceAbout(VoiceSession.About(context.getString(R.string.voice_note_task, name), prompt))
        }
    }

    @MainThread
    internal fun assist() {
        val live = skydiveHolder.isInitialized() && skydive.state != Skydive.State.Off
        when (AskScreenActivity.Answer.to(live, ScreenAgent.control?.locked(), skydiveFirst)) {
            AskScreenActivity.Answer.AlreadyListening -> Unit
            AskScreenActivity.Answer.Skydive -> if (!goLive(null, null)) askAboutScreen(LEAVE_MS)
            AskScreenActivity.Answer.OrbAfterLooking -> askAboutScreen(LEAVE_MS)
            AskScreenActivity.Answer.OrbAtOnce -> askAboutScreen()
        }
    }

    fun askAboutScreen(afterMs: Long = 0) {
        scope.launch {
            if (afterMs > 0) delay(afterMs)
            val look = look()
            if (Speech.available(context)) {
                runCatching { InstantActivity.startInstantly(context, AskOverActivity.asking(context, look)) }.onFailure { Log.w(TAG, "can't open the orb", it) }
            } else {
                look?.picture?.let { voice.attachPicture(it, "image/jpeg") }
                voiceAbout(look?.about)
            }
        }
    }

    private var lookedAt = 0L

    fun lookForVoice() {
        val now = SystemClock.uptimeMillis()
        if (now - lookedAt < LOOK_AGAIN_MS) return
        lookedAt = now
        scope.launch { look()?.let(voice::lookAt) }
    }

    private suspend fun look(): VoiceSession.Look? =
        coroutineScope {
            val c = ScreenAgent.control?.takeUnless { it.locked() } ?: return@coroutineScope null
            val glance = async { c.glance() }
            val view = c.read()?.takeIf { it.app.pkg != context.packageName && it.nodes.isNotEmpty() }
            if (view == null) {
                glance.cancel()
                return@coroutineScope null
            }
            val shot = glance.await()?.let { jpeg -> withContext(Dispatchers.IO) { File(context.cacheDir, "orb-screen.jpg").also { f -> f.writeBytes(jpeg) } } }
            VoiceSession.Look(VoiceSession.About(context.getString(R.string.voice_note_screen, view.app.label), screenPrompt(view.app.label, view.json(), shot != null)), shot?.let(Uri::fromFile))
        }

    private fun voiceAbout(about: VoiceSession.About?) {
        runCatching { context.startActivity(VoiceActivity.asking(context, about)) }.onFailure { Log.w(TAG, "can't open voice", it) }
    }

    private val phoneCommands by lazy { PhoneCommands(context, proot, location, calendar, phoneFolders, visible = { activities.any || (voiceSession.isInitialized() && voice.busy) }) { screenCommands } }

    private val launcherCommands by lazy { LauncherCommands(steps, { widgets.airpods }, { widgets.surroundings }, { computerLink }, { deviceSync }, { androidCommands.linkPhone }) }

    private val androidCommands by lazy {
        AndroidCommands(
            context,
            { widgets.isApp(it) },
            { widgets.appWidgets },
            { widgets.activePage },
            { widgets.services },
            { style.style[Style.AGENTS_PHONE] },
            { style.style[Style.AGENTS_PHONE] && style.style[Style.AGENTS_TEXTS] },
            { style.style[Style.AGENTS_PHONE] && style.style[Style.AGENTS_MCP] },
        ) { screenCommands }
    }

    private val phoneBridge by lazy { PhoneBridge(context, proot, phoneCommands.all + launcherCommands.all + androidCommands.all, LauncherCommands.UNLISTED, scope) }

    /** Computers linked through the Omarchy plugin, over SSH to the guest. */
    val computerLink: ComputerLink by lazy { ComputerLink(context, proot, widgets, themes, scope, { deviceSync.devices.isNotEmpty() }, { style.style[Style.LINK_PHONE] }).also { it.onPauseChanged = { deviceSync.pauseChanged() } } }

    internal val browserLink by lazy { BrowserLink(context, scope, { androidCommands.linkPhone }, computerLink.clip) }

    val deviceSync: DeviceSync by lazy { DeviceSync(context, proot, { computerLink.phoneId }, { computerLink.paused }, scope) }

    val speaker = Speaker(context) { Skydive.savedKey(context) }

    private val voiceSession: Lazy<VoiceSession> = lazy { VoiceSession(context, proot, agents, speaker, { since -> screenUsedAt > since }, { path -> screenCommands.tookShot(path) }, { screenCommands.trail() }, ::fastPath, ::startSkydive, ::quickSkydive, ::soonSkydive, ::stopScreen, { screenCommands.goOn() }, { quickPhone.does(it) }, { ScreenAgent.control != null && skydive.hasKey && skydive.state == Skydive.State.Off }, { if (skydive.answers == Skydive.Answers.Auto) androidApps.apps.map { it.label } else null }, VoiceSession.Tasks({ screenTasks.match(it) != null }, screenTasks::save).takeIf { ScreenAgent.declared(context) }, ::typedToVoice, { skydive.hearsItself }) { AssistActivity.front != null }.also(::showVoiceLive).also(::sampleScreen).also { Speech.microphone = HeadsetMicrophone(context, headphones, mics) { line -> scope.launch { voice.log.note(line) } } }.also { scope.launch { readAloud.sync() } } }

    private fun sampleScreen(session: VoiceSession) {
        scope.launch {
            snapshotFlow { session.feed.live && session.feed.source == VideoFeed.Source.Screen }.collectLatest { on ->
                while (on) {
                    delay(SCREEN_FRAME_MS)
                    val c = ScreenAgent.control?.takeUnless { it.locked() } ?: continue
                    if (c.front()?.pkg == context.packageName) continue
                    c.glance()?.let { session.feed.add(it) }
                }
            }
        }
    }

    val liveUpdates = LiveUpdates(context, { style.style[Style.LIVE_UPDATES] }, { style.style[Style.LIVE_TIMER] }, { style.style[Style.LIVE_SAMSUNG] })

    private fun showVoiceLive(session: VoiceSession) {
        scope.launch {
            snapshotFlow {
                if (!session.busy) return@snapshotFlow null
                val recent = screenStep?.takeIf { style.style[Style.LIVE_STEPS] && System.currentTimeMillis() - it.second < STEP_SHOWN_MS && it.second >= session.since }
                val step = recent?.first?.let(::stepText) ?: session.steps.lastOrNull()?.trim()
                Triple(session.agent?.name, if (screenHeld) context.getString(R.string.live_paused) else step, screenHeld)
            }.collect { working ->
                if (working == null) {
                    liveUpdates.clear(VOICE_LIVE)
                    screenHeld = false
                } else {
                    val tap = PendingIntent.getActivity(context, VOICE_LIVE.hashCode(), VoiceActivity.back(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    val extra = if (session.orb(Orb.LiveReply)) VoiceLiveAction.actions(context, held = working.third, screen = ScreenAgent.declared(context)) else emptyList()
                    liveUpdates.show(VOICE_LIVE, working.first ?: context.getString(R.string.activity_voice), working.second ?: context.getString(R.string.agent_thinking), chip = working.first, tap = tap, stop = stopAction(), extra = extra)
                }
            }
        }
    }
    val voice by voiceSession

    init {
        agents.release = { agent -> voiceSession.isInitialized() && voice.release(agent.bin) }
    }
    val updates = SystemUpdates(proot, pacman, agents)

    val launcherUpdates = LauncherUpdates(context)

    val announcements = dev.omalauncher.net.Announcements(context)
    val gitHubStars = dev.omalauncher.net.GitHubStars(context)
    val hallOfFame = dev.omalauncher.ui.settings.HallOfFamePosts(context)
    val gpu = Gpu(context, proot, pacman)

    private val dns = LinuxDns(context, proot.rootfs)

    private val launcherFiles =
        Provisioner(
            proot.filesDir,
            LauncherData.LAUNCHER_MANIFEST,
            listOf(widgets::managed, style::managed),
            cache = File(context.cacheDir, "launcher-managed.cache"),
            stamp = { appStamp(context) },
        )

    private val provisioner: Provisioner =
        Provisioner(
            proot.filesDir,
            LauncherData.GUEST_MANIFEST,
            listOf(
                { defaultApps(proot.applications, omaterminal = TerminalLibrary.available) },
                { rootFlags(proot.home) },
                { bundledIcons(context, proot.home) },
                { guestSymbolFont(context, proot.rootfs) },
                openBridge::managed,
                { phoneBridge.managed() },
                { computerLink.managed() },
                { deviceSync.managed() },
                proot::managed,
                pacman::managed,
                agents::managed,
                themes::managed,
                widgets::guestManaged,
            ),
        )
    val bootstrap = Bootstrap(context, proot, agents, pacman, provisioner)

    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.e(TAG, "background job failed", e) })

    val looks = ShortcutLooks(context, androidApps, linuxApps, widgets, scope)

    val terminalWindows = TerminalWindows(proot, scope, FontFilesCache { File(context.cacheDir, "terminal-fonts") })
    val backgroundAgents =
        BackgroundAgents(
            context,
            scope,
            agent = { agents.default?.let { it.bin to it.name } },
            prompt = { agentPrompt(it) },
            shell = { command, seconds -> widgets.services.cmd(command, seconds) },
            fallback = { ask -> routines.fire("ask:$ask") },
            live = { style.style[Style.LIVE_UPDATES] },
            ended = { what, code -> proot.ended(what, code) },
        )
    val routines: Routines =
        Routines(
            context,
            style,
            location,
            scope,
            { calendar.updates() },
            { widgets.services.androidUpdates("notifications") },
            { command -> widgets.services.cmd(command, ROUTINE_SHELL_SECONDS) },
            { ask -> if (style.style[Style.AGENTS_BACKGROUND]) backgroundAgents.run(ask) else routines.fire("ask:$ask") },
            { name -> runScreenTask(name) },
        )
    private var started = false

    internal val childLimit =
        ChildLimit.on(context) { what ->
            context.postNotification(
                "child-limit",
                context.getString(R.string.child_limit_title),
                context.getString(R.string.child_limit_told, what),
                context.getString(R.string.child_limit_told_how),
                openIntent = SettingsActivity.intent(context, SettingsPage.Linux, homePage = null),
            )
        }

    init {
        childLimit.expected = { proot.stopped }
        proot.ended = { what, code -> scope.launch { childLimit.ended(what ?: context.getString(R.string.child_limit_linux), code) } }
    }

    private val prefs = LauncherData.prefs(context)

    /** Installs from before Linux was optional count as done. */
    var launcherReady by mutableStateOf(prefs.getBoolean(SETUP_DONE, false) || bootstrap.wanted)
        private set

    val linux: LinuxSession =
        LinuxSession(
            bootstrap,
            proot,
            LinuxServices(),
            scope,
            wasStopped = prefs.getBoolean(LINUX_STOPPED, false),
            saveStopped = { stopped -> prefs.edit { putBoolean(LINUX_STOPPED, stopped) } },
            keepAlive = ::setService,
        )

    private suspend fun reportWallpaperProblems() {
        var known = emptyList<String>()
        snapshotFlow { Triple(style.style, themes.current, widgets.specs.toList()) to style.errors }
            .collectLatest { (inputs, errors) ->
                val (style, theme, specs) = inputs
                if (theme == null || specs.isEmpty()) return@collectLatest
                val files = specs.associate { it.file.name to WallpaperFile(it.kind, it.program != null) }
                val problems = withContext(Dispatchers.IO) { wallpaperProblems(style, theme.name, files) { theme.backgroundNamed(it) != null } }
                val solved = known - problems.toSet()
                known = problems
                if (solved.isNotEmpty()) this.style.solved(solved)
                (problems - errors.toSet()).forEach(this.style::report)
            }
    }

    init {
        // Saved, so removing Linux later doesn't bring the first-run screen back.
        if (launcherReady) prefs.edit { putBoolean(SETUP_DONE, true) }
        // Android's share sheet lists Linux only while it's installed; ShareInActivity's alias starts off
        scope.launch {
            bootstrap.state.collect { state ->
                when (state) {
                    LinuxState.Installed -> ShareInActivity.listedInShareSheet(context, true)
                    LinuxState.NotInstalled, LinuxState.Removing -> ShareInActivity.listedInShareSheet(context, false)
                    else -> Unit
                }
            }
        }
        themes.loadPalette()
        style.onExternalChange = { old, new ->
            val changed = new.changed(old)
            if (Style.THEME.key in changed || Style.BACKGROUND.key in changed) scope.launch { themes.followStyle() }
        }
        scope.launch {
            snapshotFlow { style.style[Style.TERMINAL_FONT] to style.style[Style.TERMINAL_TEXT] }.drop(1).collect { terminalFont.write() }
        }
        scope.launch {
            snapshotFlow { style.style[Style.FONT] }.drop(1).collect { launcherFont.apply() }
        }
        scope.launch { reportWallpaperProblems() }
        androidApps.iconsFirst = {
            usage.recent.take(20).filter { it.startsWith("a:") }.mapTo(HashSet()) { it.substringAfter(':') } + widgets.shortcuts.items.mapNotNull(looks::androidKeyOf)
        }
        androidApps.iconPack = style.style[Style.ICON_PACK]
        scope.launch {
            snapshotFlow { style.style[Style.ICON_PACK] }.drop(1).collect { androidApps.iconPack = it }
        }
        androidApps.onUninstalled = widgets.shortcuts::removePackage
        androidApps.start()
        keyboard.onShortcut = { code ->
            when (code) {
                KeyEvent.KEYCODE_ENTER -> true.also { terminal(null, "Terminal") }
                KeyEvent.KEYCODE_W -> wm.focused?.let { wm.close(it) } != null
                else -> false
            }
        }
        wm.created = { window -> if (followsTerminalFont(window.appId)) terminalFont.track(window) }
        wm.focusGained = { window -> wm.zoom(window, terminalFont.catchUp(window)) }
        wm.openAppWindow = { handle ->
            // Recents shows the activity's manifest label, not the task description's: hence the aliases in the manifest.
            val window = wm.windowByHandle(handle)
            val name = window?.let { displayName(it.appId, it.title) }
            openWindowTask(name, agentOf(window?.appId.orEmpty(), name), "omarchy://window/$handle")
        }
    }

    private fun openWindowTask(
        name: String?,
        agent: Agent?,
        uri: String,
    ) {
        val activity =
            when (name) {
                "Terminal" -> "TerminalWindow"
                OMATERMINAL_COMMAND -> "OmaterminalWindow"
                "btop" -> "BtopWindow"
                else -> agent?.windowAlias ?: "LinuxWindowActivity"
            }
        InstantActivity.startInstantly(
            context,
            Intent()
                .setClassName(context, "dev.omalauncher.$activity")
                .setData(uri.toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
        )
    }

    fun start() {
        if (started) return
        started = true
        if (ScreenAgent.declared(context)) screenApps.forgetUnless(ScreenAgent.enabled(context))
        scope.launch {
            withContext(Dispatchers.IO) {
                launcherFiles.sync()
                agents.load()
            }
            if (bootstrap.wanted) scope.launch { linuxApps.refresh() } else linuxApps.listed = true
            widgets.start()
            themes.load()
            style.start()
            routines.start()
            PresetSwitch(scope) { widgets.services.androidUpdates("battery") }.start()
            SmartStacks(scope, widgets.stacks, widgets.services::androidUpdates, widgets.services.media::playingPackage).start()
            scope.launch { snapshotFlow { style.style[Style.AGENTS_PHONE] && style.style[Style.AGENTS_MCP] }.drop(1).collect { if (linux.running) registerMcp() } }
            scope.launch { snapshotFlow { agents.installed.map { it.bin }.toSet() }.drop(1).collect { if (linux.running) registerMcp(force = true) } }
            scope.launch { snapshotFlow { style.style[Style.LINK_PHONE] }.collect { on -> if (on) browserLink.start() else browserLink.stop() } }
            if (launcherReady) scope.launch { themes.ensureReleaseRetrying() }
            if (launcherReady) scope.launch { compiler.afterUpdate() }
            linux.resume()
        }
    }

    fun finishWelcome() {
        prefs.edit { putBoolean(SETUP_DONE, true) }
        launcherReady = true
        scope.launch { themes.ensureReleaseRetrying() }
    }

    private fun setService(on: Boolean) {
        // Android 12+ refuses a foreground service started from the background; the work then goes on without it.
        runCatching { LinuxService.set(context, on) }.onFailure { Log.w(TAG, "cannot start the service", it) }
    }

    private fun syncGuest() {
        if (linux.running) provisioner.sync()
        registerMcp()
    }

    private var mcpRegistered: Boolean? = null

    private fun registerMcp(force: Boolean = false) {
        val on = style.style[Style.AGENTS_PHONE] && style.style[Style.AGENTS_MCP]
        if (!force && mcpRegistered == on) return
        mcpRegistered = on
        scope.launch {
            runCatching { widgets.services.cmd(McpSetup.command(on), MCP_SETUP_SECONDS) }.onFailure { mcpRegistered = null }
            val hasCursor = agents.installed.any { it.bin == "cursor-agent" }
            runCatching {
                withContext(Dispatchers.IO) {
                    val cursor = File(proot.home, McpSetup.CURSOR)
                    if (hasCursor || cursor.isFile) {
                        McpSetup.mcpServersJson(cursor.takeIf { it.isFile }?.readText(), on)?.let { text ->
                            cursor.parentFile?.mkdirs()
                            cursor.writeText(text)
                        }
                    }
                }
            }.onFailure { Log.w(TAG, "can't set up cursor's mcp.json", it) }
        }
    }

    private inner class LinuxServices : GuestServices {
        private var started = false

        override suspend fun beforeRunning() {
            if (started) {
                terminalFont.write()
                withContext(Dispatchers.IO) { dns.start() }
                return
            }
            started = true
            updateOutput()
            val clipboard = AndroidClipboard(context, guestImages, server::clipboardChanged)
            synchronized(server) { server.selection.system = clipboard }
            context.registerComponentCallbacks(
                object : ComponentCallbacks {
                    override fun onConfigurationChanged(newConfig: Configuration) = updateOutput()

                    @Deprecated("Deprecated in Java")
                    override fun onLowMemory() = Unit
                },
            )
            withContext(Dispatchers.IO) {
                server.start()
                proot.procShim.start()
                openBridge.start()
                phoneBridge.start()
                dns.start()
            }
        }

        override suspend fun running() {
            registerMcp(force = true)
            scope.launch { launcherFont.apply() }
            scope.launch { refreshApps() }
            themes.renderGuest()
            withContext(Dispatchers.IO) {
                provisioner.sync()
                audio.start()
                sessionBus.start()
                synchronized(server) { server.input.setKeymap(proot.keymap.path) }
                agents.load()
            }
            widgets.linuxChanged(true)
            computerLink.linuxChanged(true)
            deviceSync.linuxChanged(true)
            refreshApps()
            withContext(Dispatchers.IO) { updates.load() }
            scope.launch {
                bootstrap.runBacklog()
                updates.check()
            }
            scope.launch { gpu.recheck() }
        }

        override fun notRunning(removing: Boolean) {
            if (removing) launcherFont.forget()
            widgets.linuxChanged(false)
            audio.stop()
            sessionBus.stop()
            computerLink.linuxChanged(false)
            deviceSync.linuxChanged(false)
        }

        override suspend fun removed() {
            withContext(Dispatchers.IO) {
                updates.forget()
                agents.load()
            }
            gpu.turnOff()
            linuxApps.clear()
        }
    }

    fun setGpu(on: Boolean) {
        if (!linux.running) return
        if (on) scope.launch { gpu.turnOn() } else gpu.turnOff()
    }

    fun checkUpdates() {
        if (linux.running) scope.launch { updates.check(force = true) }
        launcherUpdates.check(force = true)
    }

    fun updateSystem() {
        scope.launch {
            updates.updateAll()
            refreshApps()
        }
    }

    private fun updateOutput() {
        val metrics = context.resources.displayMetrics
        val mmPerPx = 25.4f / metrics.xdpi
        val scale = outputScale()
        server.updateOutput(
            OutputInfo(
                metrics.widthPixels,
                metrics.heightPixels,
                scale,
                (metrics.widthPixels * mmPerPx).toInt(),
                (metrics.heightPixels * mmPerPx).toInt(),
            ),
        )
        terminalFont.update(metrics.density, context.resources.configuration.fontScale, scale, metrics.widthPixels)
    }

    /** wl_output scales are integers. */
    private fun outputScale() =
        context.resources.displayMetrics.density
            .toInt()
            .coerceIn(1, 4)

    fun retryUpdates() {
        if (linux.running) scope.launch { bootstrap.runBacklog() }
    }

    private var screens = 0

    fun screenStarted() {
        if (screens++ == 0) proot.procShim.setActive(true)
        if (linux.running) scope.launch { updates.check() }
    }

    fun screenStopped() {
        screens = (screens - 1).coerceAtLeast(0)
        if (screens == 0) proot.procShim.setActive(false)
    }

    val appsListed get() = androidApps.listed && linuxApps.listed && widgets.allLoaded

    fun installMissing(apps: List<MissingApp>) {
        scope.launch {
            missingApps.install(apps)
            packagesChanged()
        }
    }

    suspend fun packagesChanged() {
        widgets.recheckDependencies()
        refreshApps()
    }

    suspend fun refreshApps() {
        if (linux.running) linuxApps.refresh()
    }

    fun uninstall(
        app: LinuxApp,
        removal: AppRemoval,
    ) {
        val sameRemoval = linuxApps.removals.filterValues { it == removal }.keys + app.id
        scope.launch {
            val removed =
                when (removal) {
                    is AppRemoval.Package -> pacman.remove(removal.name)
                    is AppRemoval.Program -> withContext(Dispatchers.IO) { removal.file.delete() }
                    is AppRemoval.Entry -> withContext(Dispatchers.IO) { removal.file.delete() }
                }
            packagesChanged()
            if (!removed) {
                Toast.makeText(context, context.getString(R.string.linux_app_uninstall_failed, app.name), Toast.LENGTH_LONG).show()
                return@launch
            }
            val listed = linuxApps.apps.mapTo(HashSet()) { it.id }
            for (id in sameRemoval - listed) widgets.shortcuts.removeLinux(id)
        }
    }

    private val launchedNames = ConcurrentHashMap<String, String>()

    private val launchedAgents = ConcurrentHashMap<String, Agent>()

    private fun followsTerminalFont(appId: String) =
        when {
            appId == "foot" -> true
            launchedNames.containsKey(appId) -> !terminalFont.hasOwnSize(appId)
            appId.startsWith(TerminalTiles.APP_ID_PREFIX) -> !terminals.hasOwnFont(appId)
            else -> false
        }

    fun terminal(
        command: String?,
        name: String,
        agent: Agent? = null,
        builtIn: Boolean = builtInTerminal,
        staysOpen: Boolean = command == null,
    ) {
        if (!linux.running) {
            openSettings(SettingsPage.Linux)
            return
        }
        if (builtIn) {
            val runs = agent ?: AGENTS.firstOrNull { it.name == name }
            val shown = windowTasks().mapNotNull { (uri, _) -> uri.takeIf { it.host == TerminalWindows.HOST }?.lastPathSegment }.toSet()
            val running = if (staysOpen) terminalWindows.withoutCard(command, name, shown) else null
            val window = running ?: terminalWindows.add(command, name, runs, terminalFont.sizeOf(command))
            openWindowTask(name, runs, "omarchy://${TerminalWindows.HOST}/${window.id}")
            return
        }
        val slug = if (agent == null || agent.name == name) name else "${agent.bin} $name"
        val appId = "omarchy." + slug.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        launchedNames[appId] = name
        if (agent != null) launchedAgents[appId] = agent
        val args = command?.let { " -e bash -c " + shellQuote(it) }.orEmpty()
        launch("foot --app-id=$appId${terminalFont.optionFor(appId, command)}$args")
    }

    val builtInTerminal get() = style.style[Style.TERMINAL_BUILT_IN] && TerminalLibrary.available

    val linuxWindowShown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun opensBuiltInTerminal(app: LinuxApp) =
        linux.running && if (app.exec == OMATERMINAL_COMMAND) TerminalLibrary.available else builtInTerminal && (app.terminal || app.exec == TERMINAL_COMMAND)

    private fun openOmaterminal() = terminal(null, OMATERMINAL_COMMAND, builtIn = TerminalLibrary.available)

    fun open(shortcut: Shortcut) {
        looks.usageKeyOf(shortcut)?.let(usage::record)
        shortcut.linux?.let { pinned -> launch(linuxApps.apps.firstOrNull { it.id == pinned.id } ?: pinned) }
        shortcut.component?.let { c -> androidApps.pinned(c, shortcut.profile)?.let(androidApps::open) ?: androidApps.open(c, shortcut.profile) }
        shortcut.androidShortcut?.let { androidApps.open(it, shortcut.profile) }
        shortcut.owl?.let(::openOwlApp)
        if (shortcut.isStore) openAppStore()
    }

    fun launch(app: LinuxApp) {
        if (app.exec == FILES_COMMAND) return openFiles()
        if (app.exec == EDIT_COMMAND) return edit()
        if (app.exec == VOICE_COMMAND) return openVoice()
        if (app.exec == OMATERMINAL_COMMAND) return openOmaterminal()
        if (app.terminal) return terminal(app.exec, app.name, staysOpen = true)
        if (app.exec == TERMINAL_COMMAND && builtInTerminal) return terminal(null, app.name)
        // Single-instance apps exit on a second launch, showing nothing. Quickshell apps (App Finder) all share the
        // app_id org.quickshell; their window title is their name.
        wm.appWindows
            .firstOrNull { (it.appId.isNotEmpty() && app.matches(it.appId)) || it.title.equals(app.name, ignoreCase = true) }
            ?.let { if (showAgain(it)) return }
        launchApp(app.exec)
    }

    private fun windowTasks(): List<Pair<Uri, ActivityManager.AppTask>> =
        context.getSystemService(ActivityManager::class.java).appTasks.mapNotNull { task ->
            runCatching { task.taskInfo?.baseIntent?.data }.getOrNull()?.let { it to task }
        }

    private fun showAgain(window: XdgToplevel): Boolean {
        val handle = wm.handleOf(window) ?: return false
        val task = windowTasks().firstOrNull { (uri, _) -> uri.host != TerminalWindows.HOST && uri.lastPathSegment == handle }?.second
        if (task == null) {
            wm.openAppWindow(handle)
            return true
        }
        return runCatching { task.moveToFront() }.isSuccess
    }

    fun displayName(
        appId: String,
        title: String,
    ): String {
        launchedNames[appId]?.let { return it }
        linuxApps.apps.firstOrNull { it.matches(appId) }?.let { return it.name }
        return title.ifEmpty { appId.ifEmpty { context.getString(R.string.home_linux_window) } }
    }

    fun agentOf(
        appId: String,
        name: String?,
    ): Agent? = launchedAgents[appId] ?: AGENTS.firstOrNull { it.name == name }

    fun iconNamed(name: String): ImageBitmap? = linuxApps.apps.firstOrNull { it.name == name }?.let { linuxApps.icon(it.id, mono = false) }

    fun openSettings(
        page: SettingsPage = SettingsPage.Settings,
        homePage: Int? = null,
    ) {
        InstantActivity.startInstantly(context, SettingsActivity.intent(context, page, homePage))
    }

    fun openStoreLink(link: StoreLink) {
        InstantActivity.startInstantly(context, SettingsActivity.intent(context, SettingsPage.Store, widgets.activePage, link))
    }

    fun openAppStore() = openSettings(SettingsPage.AppStore, widgets.activePage)

    fun openOwlApp(name: String) {
        if (widgets.isApp(name)) InstantActivity.startInstantly(context, OwlAppActivity.intent(context, name))
    }

    fun openVoice() {
        InstantActivity.startInstantly(context, Intent(context, VoiceActivity::class.java))
    }

    internal var tunesVoice by mutableStateOf(false)

    internal var voiceLanding: Landing? = null

    fun openVoiceSettings(landing: Landing? = null) {
        voiceLanding = landing
        tunesVoice = true
        openVoice()
    }

    val voiceInFront get() = VoiceActivity.front != null || AssistActivity.front != null

    fun voiceAside() = AssistActivity.aside() || VoiceActivity.front?.backInstantly() != null

    fun startForAssist(): Boolean {
        if (!bootstrap.wanted || linux.stopped) {
            openSettings(SettingsPage.Linux)
            return false
        }
        start()
        return true
    }

    fun pickAgents() = openSettings(SettingsPage.Agents)

    fun logIn(agent: Agent) = terminal(agent.command, agent.name, agent)

    fun backToVoice() {
        InstantActivity.startInstantly(context, VoiceActivity.back(context))
    }

    fun editByVoice(spec: WidgetSpec) {
        InstantActivity.startInstantly(context, VoiceActivity.edit(context, spec.file.name))
    }

    fun openFiles(path: String? = null) {
        InstantActivity.startInstantly(context, Intent(context, FilesActivity::class.java).putExtra(FilesActivity.EXTRA_PATH, path))
    }

    fun edit(
        path: String? = null,
        done: String? = null,
    ) {
        InstantActivity.startInstantly(context, EditorActivity.intent(context, path, done))
    }

    fun launch(
        command: String,
        onExit: () -> Unit = {},
    ) = start(command, keepChildren = false, onExit)

    /** Some apps' commands only start the app and exit. */
    fun launchApp(command: String) = start(command, keepChildren = true) {}

    private fun start(
        command: String,
        keepChildren: Boolean,
        onExit: () -> Unit,
    ) {
        if (!linux.running) {
            openSettings(SettingsPage.Linux)
            onExit()
            return
        }
        val name = LogText.command(command)
        Log.i(TAG, "launch: $name")
        thread(name = "guest-launch", isDaemon = true) {
            var lines = 0
            val code =
                runCatching {
                    proot.run("exec $command", keepChildren) {
                        lines++
                        if (BuildConfig.DEBUG) Log.i(TAG, "[${command.take(24)}] $it")
                    }
                }.getOrElse { -1 }
            Log.i(TAG, "exited $code: $name, $lines lines of output")
            onExit()
        }
    }

    companion object {
        private const val TAG = "runtime"
        private const val VOICE_LIVE = "voice"
        private const val ADDED_MS = 20_000L
        private const val STEP_SHOWN_MS = 30_000L
        private const val LOOK_AGAIN_MS = 1_500L
        private const val SCREEN_FRAME_MS = 1_000L
        private const val TASK_LIVE = "task"
        private const val STOP_REQUEST = 6101
        private const val WAIT_LIVE = "wait"
        private const val WOKEN_MS = 6_000L
        private const val LEAVE_MS = 350L
        private const val STOP_LASTS_MS = 15_000L
        private const val ROUTINE_SHELL_SECONDS = 120
        private const val MCP_SETUP_SECONDS = 120
        private const val SETUP_DONE = "setup_done"
        private const val LINUX_STOPPED = "linux_stopped"
    }
}
