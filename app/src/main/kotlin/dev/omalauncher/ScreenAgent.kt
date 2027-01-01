package dev.omalauncher

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import dev.omalauncher.linux.LinuxApp
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.system.ScreenAccess
import dev.omalauncher.system.ScreenApps
import dev.omalauncher.system.Elsewhere
import dev.omalauncher.system.NobodyThere
import dev.omalauncher.system.registerNotExported
import dev.omalauncher.ui.Overlay
import dev.omalauncher.ui.voice.AnswerCard
import dev.omalauncher.ui.voice.ApprovalCard
import dev.omalauncher.ui.voice.FloatingBubble
import dev.omalauncher.ui.voice.ScreenAskCard
import dev.omalauncher.ui.voice.SkydivePill
import dev.omalauncher.ui.voice.SkydiveDrawings
import dev.omalauncher.skydive.Mark
import dev.omalauncher.ui.voice.TapOutline
import dev.omalauncher.ui.voice.InputWatch
import dev.omalauncher.ui.voice.TypingMic
import dev.omalauncher.ui.voice.WatcherPill
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.VoiceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.SystemClock
import kotlinx.coroutines.flow.collectLatest
import dev.omalauncher.system.ShakeToStop
import dev.omalauncher.system.VolumeKeys
import dev.omalauncher.system.buzz

class ScreenAgent : AccessibilityService() {
    private val host get() = (application as? App)?.runtime

    private val bubble by lazy { FloatingBubble(this) { host } }

    private val answer by lazy { Overlay(this, Gravity.BOTTOM, wide = true) }

    private var card: Overlay? = null

    private var cardFor: ScreenApps.Ask? = null

    private val access =
        ScreenAccess(
            this,
            object : ScreenAccess.Ours {
                override suspend fun aside() {
                    val moved = withContext(Dispatchers.Main) { host?.voiceAside() == true }
                    if (moved) delay(ASIDE_MS)
                }

                override fun hide(hidden: Boolean): Boolean {
                    val answered = answer.shown
                    if (answered) answer.visible(!hidden)
                    return answered
                }

                override fun letThrough(area: RectF): Boolean {
                    if (watcher?.lets(through = true) == true) return true
                    val under = pill?.bounds()?.let { RectF.intersects(RectF(it), RectF(area.left - 1, area.top - 1, area.right + 1, area.bottom + 1)) } == true
                    if (under) pill?.touchable(false)
                    return bubble.letThrough(area) || under
                }

                override fun touchable() {
                    watcher?.lets(through = false)
                    bubble.touchable()
                    pill?.touchable(true)
                }

                override fun touched() = bubble.touched

                override fun asking() = card != null || (answer.shown && host?.voice?.approvals?.isNotEmpty() == true)

                override fun linuxApps() = host?.linuxApps?.apps.orEmpty()

                override fun launch(app: LinuxApp) {
                    host?.launch(app)
                }

                override fun mirrored(screen: Pair<Int, Int>) = host?.mirrored(screen)

                override suspend fun flash(area: Rect) {
                    if (watcher != null || host?.voice?.orb(Orb.Flash) != true || area.isEmpty) return
                    withContext(Dispatchers.Main) {
                        main.removeCallbacks(hideFlash)
                        showFlash(area)
                        if (pill != null) main.postDelayed(hideFlash, FLASH_MS)
                    }
                    if (pill != null) return
                    try {
                        delay(FLASH_MS)
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main) { flashed.hide() }
                    }
                }
            },
            words = { host?.words },
        )

    private var screenEvents: BroadcastReceiver? = null

    private val flashed by lazy { Overlay(this, movable = true, passThrough = true) }

    private val hideFlash = Runnable { flashed.hide() }

    private val drawings by lazy { Overlay(this, passThrough = true, wholeScreen = true) }

    private var pill: Overlay? = null

    private var watcher: Watcher? = null

    private var watcherPill: Overlay? = null

    @MainThread
    private fun startWatching(name: String): Boolean {
        val skydive = host?.skydive ?: return false
        if (watcher != null) return true
        val hand =
            object : Watcher.Hand {
                override suspend fun press(
                    word: String,
                    at: Pair<Float, Float>,
                ) = skydive.follow(word, at)

                override suspend fun swipe(
                    from: Pair<Float, Float>,
                    to: Pair<Float, Float>,
                    ms: Long,
                ) = skydive.followed(from, to, ms)
            }
        val w = Watcher(this, scope, access.reader, hand, name, ::watched)
        watcher = w
        hearMore(true)
        takeKeys(true)
        w.start()
        val over = Overlay(this, movable = true, keepsScreenOn = true)
        watcherPill = over
        over.show { WatcherPill(w, onDrag = { dx, dy -> over.bounds()?.let { over.place((it.left + dx).toInt(), (it.top + dy).toInt()) } }, onCancel = ::stopWatching) }
        over.place(resources.displayMetrics.widthPixels / 8, resources.displayMetrics.heightPixels / 12)
        return true
    }

    @MainThread
    private fun watched(w: Watcher) {
        if (watcher !== w) return
        stopWatching()
        if (w.steps.isEmpty()) return Toast.makeText(this, R.string.skydive_shown_nothing, Toast.LENGTH_LONG).show()
        host?.skydive?.shown = Skydive.Shown(w.name, w.steps, w.endsAtSecret)
        startActivity(Intent(this, ShownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @MainThread
    private fun stopWatching() {
        val w = watcher ?: return
        watcher = null
        w.stop()
        watcherPill?.destroy()
        watcherPill = null
        hearMore(false)
        takeKeys(works || pill != null)
    }

    @MainThread
    private fun hearMore(on: Boolean) {
        val info = serviceInfo ?: return
        info.eventTypes = if (on) info.eventTypes or SHOWN_BY_HAND else info.eventTypes and SHOWN_BY_HAND.inv()
        serviceInfo = info
    }

    private val clearDrawings = Runnable { drawings.hide() }

    @MainThread
    private fun showDrawings(
        marks: List<Mark>,
        forMs: Long,
    ) {
        main.removeCallbacks(clearDrawings)
        drawings.hide()
        if (marks.isEmpty()) return
        drawings.show { SkydiveDrawings(marks) }
        main.postDelayed(clearDrawings, forMs)
    }

    @MainThread
    private fun showPill(on: Boolean) {
        val host = host
        val skydive = host?.skydive
        pill?.destroy()
        pill = null
        if (!on || skydive == null) {
            takeKeys(works || watcher != null)
            return drawings.hide()
        }
        takeKeys(true)
        val over = Overlay(this, movable = true, keepsScreenOn = host.voice.orb(Orb.Awake), onOutside = ::userTouched)
        pill = over
        val screen = resources.displayMetrics
        var at = skydive.pillAt.let { (x, y) -> (x * screen.widthPixels) to (y * screen.heightPixels) }
        var size = 0 to 0

        fun move(
            dx: Float,
            dy: Float,
        ) {
            val most = resources.displayMetrics
            at = (at.first + dx).coerceIn(0f, (most.widthPixels - size.first).coerceAtLeast(0).toFloat()) to (at.second + dy).coerceIn(0f, (most.heightPixels - size.second).coerceAtLeast(0).toFloat())
            over.place(at.first.toInt(), at.second.toInt())
        }
        over.show {
            SkydivePill(
                skydive,
                onDrag = ::move,
                onSized = { width, height ->
                    size = width to height
                    main.post { if (pill === over) move(0f, 0f) }
                },
                onDropped = { resources.displayMetrics.let { skydive.pillAt = at.first / it.widthPixels to at.second / it.heightPixels } },
                onType = { startActivity(Intent(this, SkydiveTypeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
        }
        over.place(at.first.toInt(), at.second.toInt())
    }

    @MainThread
    private fun userTouched(
        at: Long,
        device: Int,
    ) {
        if (card != null || access.ownFinger(at, device)) return
        host?.skydive?.touched()
    }

    private val awakeHolder by lazy { Overlay(this, keepsScreenOn = true, passThrough = true) }

    private val shake by lazy {
        ShakeToStop(this) { main.post { host?.stopEverything() } }
    }

    private val volume by lazy {
        VolumeKeys(
            later = { ms, run ->
                val due = Runnable(run)
                main.postDelayed(due, ms)
                val drop: () -> Unit = { main.removeCallbacks(due) }
                drop
            },
            lower = { getSystemService(AudioManager::class.java)?.adjustVolume(AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) },
            stop = {
                watcher?.finish()
                host?.stopEverything()
                buzz(this)
            },
            talk = ::talk,
        )
    }

    private var hasKeys = false

    @MainThread
    private fun takeKeys(on: Boolean) {
        if (on == hasKeys) return
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        info.flags = if (on) info.flags or flag else info.flags and flag.inv()
        serviceInfo = info
        hasKeys = on
        if (!on) volume.reset()
    }

    @MainThread
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!hasKeys || event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (event.action == KeyEvent.ACTION_DOWN) volume.down() else volume.up()
        return true
    }

    @MainThread
    private fun talk(on: Boolean) {
        val host = host?.takeIf { watcher == null } ?: return
        if (pill != null) host.skydive.held(on) else if (on) buttonPressed()
    }

    @MainThread
    private fun showFlash(area: Rect) {
        val d = resources.displayMetrics.density
        flashed.hide()
        flashed.show { TapOutline((area.width() / d).dp, (area.height() / d).dp) }
        flashed.place(area.left, area.top)
    }

    private var overApp by mutableStateOf(false)

    private var awake by mutableStateOf(true)

    private val main = Handler(Looper.getMainLooper())

    private val scope = MainScope()

    private val noApp = Runnable { overApp = access.reader.showsApp() }

    private val typingMic by lazy { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) TypingMic(this, access.reader, scope) { host } else null }

    private var micShown = false

    private val fieldChanged = Runnable { lookForKeyboard() }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreateInputMethod(): InputMethod =
        InputWatch(this) {
            main.removeCallbacks(fieldChanged)
            main.postDelayed(fieldChanged, LOOK_AGAIN_MS)
        }

    @MainThread
    private fun lookForKeyboard() {
        val wanted = awake && watcher == null && host?.voice?.orb(Orb.TypingMic) == true
        if (!wanted && !micShown) return
        micShown = wanted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) typingMic?.look(wanted)
    }

    private var usesButton = false

    private var works = false

    private var front: String? = null

    private val button =
        object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) = buttonPressed()
        }

    private val lookAgain =
        Runnable {
            awake = !access.locked()
            lookForKeyboard()
            if (access.reader.showsApp()) {
                main.removeCallbacks(noApp)
                overApp = true
            } else if (overApp) {
                main.postDelayed(noApp, NO_APP_MS)
            }
        }

    @MainThread
    override fun onServiceConnected() {
        connected = this
        lookAgain.run()
        screenEvents =
            registerNotExported(
                IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
            ) {
                val off = it.action == Intent.ACTION_SCREEN_OFF
                awake = !off && !access.locked()
                if (off) cardFor?.reply?.complete(ScreenApps.Reply.None)
                if (off) watcher?.finish()
            }
        val host = host ?: return
        val voice = host.voice
        scope.launch { snapshotFlow { bubbleWanted(host) }.collect { if (it) bubble.show() else bubble.hide() } }
        scope.launch { snapshotFlow { awake && overApp && !host.voiceInFront && (voice.approvals.isNotEmpty() || voice.unseen != null) }.collect { if (it) showAnswer(host) else answer.hide() } }
        scope.launch { snapshotFlow { voice.talkHere }.collect(::useButton) }
        scope.launch {
            snapshotFlow { Triple(voice.busy, host.screenUsedAt, voice.orb(Orb.Awake) to voice.orb(Orb.Shake)) }.collectLatest { (busy, used, wanted) ->
                val (keepAwake, shakeStops) = wanted
                val left = used + AWAKE_MS - SystemClock.uptimeMillis()
                val working = busy || left > 0
                if (keepAwake && working) awakeHolder.show { TapOutline(1.dp, 1.dp) } else awakeHolder.hide()
                shake.listen(shakeStops && working)
                works = working
                takeKeys(working || pill != null || watcher != null)
                if (working && !busy) {
                    delay(left)
                    awakeHolder.hide()
                    shake.listen(false)
                    works = false
                    takeKeys(pill != null || watcher != null)
                }
            }
        }
    }

    @MainThread
    private fun useButton(on: Boolean) {
        if (on == usesButton) return
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON
        info.flags = if (on) info.flags or flag else info.flags and flag.inv()
        serviceInfo = info
        if (on) accessibilityButtonController.registerAccessibilityButtonCallback(button, main) else accessibilityButtonController.unregisterAccessibilityButtonCallback(button)
        usesButton = on
    }

    @MainThread
    private fun buttonPressed() {
        val host = host ?: return
        val voice = host.voice
        val here = overApp && !host.voiceInFront && voice.homeBubble
        when {
            !here -> if (voice.phase == VoiceSession.Phase.Off) host.openVoice() else host.backToVoice()
            voice.phase == VoiceSession.Phase.Off && !voice.wakeHere() -> host.openVoice()
            else -> bubble.talkNow()
        }
    }

    @MainThread
    private fun wakeHere(): Boolean {
        val host = host ?: return false
        val voice = host.voice
        if (!overApp || host.voiceInFront || !voice.homeBubble) return false
        if (voice.phase == VoiceSession.Phase.Off && !voice.wakeHere()) return false
        if (voice.orb(Orb.Screen) && !voice.busy) host.lookForVoice()
        return true
    }

    private fun showAnswer(host: Runtime) =
        answer.show {
            val waiting = host.voice.approvals.firstOrNull()
            if (waiting != null) {
                ApprovalCard(host.voice, waiting, host.voice.agent?.name.orEmpty())
                return@show
            }
            host.voice.unseen?.let { text ->
                AnswerCard(text, onOpen = {
                    host.voice.seen()
                    host.backToVoice()
                }, onClose = host.voice::seen)
            }
        }

    private fun bubbleWanted(host: Runtime): Boolean =
        awake && overApp && !host.voiceInFront && host.voice.homeBubble && host.voice.phase != VoiceSession.Phase.Off

    private var away: ScreenAccess? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        away?.let { if (event != null && it.reader.owns(event)) return it.changed(event) }
        if (event != null) watcher?.heard(event)
        access.changed(event)
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.packageName?.toString() != front) {
                front = event.packageName?.toString()
                access.frontChanged()
            }
            main.removeCallbacks(lookAgain)
            main.postDelayed(lookAgain, LOOK_AGAIN_MS)
        }
    }

    override fun onInterrupt() = Unit

    @MainThread
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bubble.turned()
    }

    @MainThread
    override fun onUnbind(intent: Intent?): Boolean {
        host?.screenApps?.forgetUnless(enabled(this))
        gone()
        return super.onUnbind(intent)
    }

    @MainThread
    override fun onDestroy() {
        gone()
        super.onDestroy()
    }

    private fun gone() {
        if (usesButton) runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(button) }
        usesButton = false
        screenEvents?.let { runCatching { unregisterReceiver(it) } }
        screenEvents = null
        stopWatching()
        scope.cancel()
        main.removeCallbacks(lookAgain)
        main.removeCallbacks(noApp)
        main.removeCallbacks(fieldChanged)
        bubble.destroy()
        answer.destroy()
        if (micShown && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) typingMic?.destroy()
        flashed.destroy()
        drawings.destroy()
        pill?.destroy()
        pill = null
        awakeHolder.destroy()
        shake.listen(false)
        volume.reset()
        cardFor?.reply?.complete(ScreenApps.Reply.None)
        card?.destroy()
        card = null
        if (connected === this) connected = null
    }

    @MainThread
    private fun show(ask: ScreenApps.Ask) {
        card?.destroy()
        cardFor = ask
        card = Overlay(this, Gravity.BOTTOM, wide = true, keepsScreenOn = true).also { it.show { ScreenAskCard(ask.app.label) { reply -> ask.reply.complete(reply) } } }
    }

    @MainThread
    private fun close(ask: ScreenApps.Ask) {
        if (cardFor !== ask) return
        cardFor = null
        card?.destroy()
        card = null
    }

    companion object {
        private var connected by mutableStateOf<ScreenAgent?>(null)

        @Volatile private var declaredHere: Boolean? = null

        val on: Boolean get() = connected != null

        val control: ScreenControl? get() = connected?.access

        fun declared(context: Context): Boolean =
            declaredHere ?: runCatching { context.packageManager.getServiceInfo(ComponentName(context, ScreenAgent::class.java), 0) }.isSuccess.also { declaredHere = it }

        fun enabled(context: Context): Boolean =
            Settings.Secure
                .getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
                .split(':')
                .any { ComponentName.unflattenFromString(it) == ComponentName(context, ScreenAgent::class.java) }

        @MainThread
        internal fun ask(ask: ScreenApps.Ask): Boolean {
            val agent = connected ?: return false
            agent.show(ask)
            return true
        }

        @MainThread
        internal fun asked(ask: ScreenApps.Ask) {
            connected?.close(ask)
        }

        @MainThread
        fun talk(): Boolean {
            val agent = connected ?: return false
            agent.buttonPressed()
            return true
        }

        @MainThread
        fun listensHere(): Boolean = connected?.wakeHere() == true

        @MainThread
        fun tick() {
            connected?.bubble?.tick()
        }

        @MainThread
        internal fun elsewhere(place: Elsewhere): ScreenAccess? {
            val agent = connected ?: return null
            return ScreenAccess(agent, NobodyThere, place) { agent.host?.words }.also { agent.away = it }
        }

        @MainThread
        internal fun leaveElsewhere() {
            connected?.away = null
        }

        @MainThread
        fun lock(): Boolean = perform(GLOBAL_ACTION_LOCK_SCREEN)

        @MainThread
        fun perform(action: Int): Boolean = connected?.performGlobalAction(action) == true

        @MainThread
        fun closeShade(): Boolean = Build.VERSION.SDK_INT >= 31 && connected?.performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) == true

        fun settings(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        @MainThread
        fun draw(
            marks: List<Mark>,
            forMs: Long = DRAWN_MS,
        ) {
            connected?.showDrawings(marks, forMs)
        }

        @MainThread
        fun watch(name: String): Boolean = connected?.startWatching(name) == true

        @MainThread
        fun skydive(on: Boolean) {
            connected?.showPill(on)
        }

        private const val SHOWN_BY_HAND = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or AccessibilityEvent.TYPE_VIEW_CLICKED
        private const val ASIDE_MS = 600L
        private const val FLASH_MS = 220L
        private const val DRAWN_MS = 12_000L
        private const val AWAKE_MS = 30_000L
        private const val LOOK_AGAIN_MS = 150L
        private const val NO_APP_MS = 700L
    }
}
