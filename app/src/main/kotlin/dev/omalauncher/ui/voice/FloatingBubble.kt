package dev.omalauncher.ui.voice

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.MainThread
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.system.hasPermission
import dev.omalauncher.ui.Overlay
import dev.omalauncher.Skydive
import dev.omalauncher.voice.BargeIn
import dev.omalauncher.voice.Lead
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.SpokenStop
import dev.omalauncher.voice.VoiceSession
import kotlin.math.hypot
import kotlin.math.roundToInt
import android.content.Intent
import dev.omalauncher.SkydiveActivity
import dev.omalauncher.VoiceActivity

class FloatingBubble(
    private val context: Context,
    private val runtime: () -> Runtime?,
) {
    private val main = Handler(Looper.getMainLooper())
    private val orb = Overlay(context, movable = true, onTouch = ::touch)
    private val bin = Overlay(context, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
    private val caption = Overlay(context, movable = true, passThrough = true)
    private var captionSize = 0 to 0
    private var captionText by mutableStateOf<String?>(null)
    private val density = context.resources.displayMetrics.density
    private val side get() = (BubbleSize.SIDE.value * density).roundToInt()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private var pressed by mutableStateOf(false)
    private var overBin by mutableStateOf(false)
    private var talk: (() -> Unit)? = null

    private var talkWhenShown = false

    private var speech: Speech? = null

    private val barge = BargeIn(context)

    private var single: Runnable? = null

    private var right = true
    private var down = BubbleSize.START
    private var x = 0
    private var y = 0
    private var startRawX = 0f
    private var startRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    var touched = false
        @MainThread get
        private set
    private var held = false
    private var settling: ValueAnimator? = null

    private val hold =
        Runnable {
            held = true
            pressed = false
            orb.haptic(HapticFeedbackConstants.LONG_PRESS)
            open()
        }

    @MainThread
    fun show() {
        if (orb.shown) return
        val rt = runtime() ?: return
        bin.show { Bin() }
        bin.visible(false)
        orb.show { Bubble(rt) }
        snap(animate = false)
    }

    @MainThread
    fun talkNow() {
        val rt = runtime() ?: return
        if (rt.skydive.state != Skydive.State.Off) return orb.haptic(HapticFeedbackConstants.CONTEXT_CLICK)
        if (rt.voice.orb(Orb.Screen) && speech?.listening != true) rt.lookForVoice()
        val t = talk
        if (orb.shown && t != null) t() else talkWhenShown = true
    }

    @MainThread
    fun tick() = orb.haptic(HapticFeedbackConstants.LONG_PRESS)

    @MainThread
    fun hide() {
        barge.stop()
        talkWhenShown = false
        single?.let(main::removeCallbacks)
        single = null
        captionText = null
        caption.hide()
        main.removeCallbacks(hold)
        settling?.cancel()
        pressed = false
        dragging = false
        touched = false
        bin.hide()
        orb.hide()
    }

    @MainThread
    fun turned() {
        if (orb.shown && !dragging) snap(animate = false)
    }

    @MainThread
    fun letThrough(area: RectF): Boolean {
        val at = orb.center() ?: return false
        if (!room().under(at, area.left, area.top, area.right, area.bottom)) return false
        orb.touchable(false)
        return true
    }

    @MainThread
    fun touchable() = orb.touchable(true)

    @MainThread
    fun destroy() {
        hide()
        orb.destroy()
        bin.destroy()
        caption.destroy()
    }

    private fun screen(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        val bounds = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        return bounds.width() to bounds.height()
    }

    private fun room() = screen().let { (w, h) -> BubbleRoom(w, h, side) }

    private fun snap(animate: Boolean) {
        val room = room()
        val toX = room.edge(right).roundToInt()
        val toY = (down * room.bottom).roundToInt()
        settling?.cancel()
        if (!animate) return moveTo(toX, toY)
        val fromX = x
        val fromY = y
        settling =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = SNAP_MS
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    moveTo((fromX + (toX - fromX) * f).roundToInt(), (fromY + (toY - fromY) * f).roundToInt())
                }
                start()
            }
    }

    private fun moveTo(
        nx: Int,
        ny: Int,
    ) {
        x = nx
        y = ny
        orb.place(nx, ny)
        placeCaption()
    }

    private fun placeCaption() {
        val (w, h) = captionSize
        if (w == 0) return
        val gap = (CAPTION_GAP_DP * density).roundToInt()
        caption.place(if (right) x - gap - w else x + side + gap, y + (side - h) / 2)
    }

    private fun open() {
        val rt = runtime() ?: return
        if (rt.voice.phase == VoiceSession.Phase.Off) rt.openVoice() else rt.backToVoice()
    }

    private fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touched = true
                settling?.cancel()
                startRawX = e.rawX
                startRawY = e.rawY
                startX = x
                startY = y
                dragging = false
                held = false
                pressed = true
                main.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                warm()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - startRawX
                val dy = e.rawY - startRawY
                if (!dragging && !held && hypot(dx, dy) > slop) {
                    dragging = true
                    pressed = false
                    main.removeCallbacks(hold)
                    bin.visible(true)
                }
                if (dragging) {
                    val room = room()
                    moveTo((startX + dx).coerceIn(room.left, room.right).roundToInt(), (startY + dy).coerceIn(0f, room.bottom).roundToInt())
                    val over = nearBin()
                    if (over && !overBin) orb.haptic(HapticFeedbackConstants.CLOCK_TICK)
                    overBin = over
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touched = false
                main.removeCallbacks(hold)
                pressed = false
                if (dragging) {
                    dragging = false
                    val drop = overBin
                    overBin = false
                    bin.visible(false)
                    if (drop) runtime()?.voice?.end()
                    val room = room()
                    right = room.onRight(x.toFloat())
                    down = room.down(y.toFloat())
                    snap(animate = true)
                } else if (!held && e.actionMasked == MotionEvent.ACTION_UP) {
                    tap()
                }
            }
        }
        return true
    }

    private fun nearBin(): Boolean {
        val (bx, by) = bin.center() ?: return false
        return room().reaches(x.toFloat(), y.toFloat(), bx, by)
    }

    private fun tap() {
        val rt = runtime() ?: return
        val voice = rt.voice
        val skyOn = rt.skydive.state != Skydive.State.Off
        val sky = skyOn || (voice.orb(Orb.Skydive) && rt.skydive.hasKey)
        val stoppable = voice.talkHere && voice.orb(Orb.DoubleStop) && (voice.busy || rt.speaker.speaking)
        if (!sky && !stoppable) return singleTap(rt)
        single?.let {
            main.removeCallbacks(it)
            single = null
            return if (skyOn || !stoppable) skydive(rt) else stopAll(rt)
        }
        single =
            Runnable {
                single = null
                singleTap(rt)
            }.also { main.postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
    }

    private fun singleTap(rt: Runtime) {
        val voice = rt.voice
        if (!voice.talkHere) {
            if (voice.phase == VoiceSession.Phase.Off || voice.typing) open() else talk?.invoke()
            return
        }
        talkHere(rt)
    }

    private fun skydive(rt: Runtime) {
        orb.haptic(HapticFeedbackConstants.CONTEXT_CLICK)
        if (rt.skydive.state != Skydive.State.Off) {
            rt.skydive.stop()
        } else {
            speech?.cancel()
            rt.voice.hush()
            runCatching { context.startActivity(Intent(context, SkydiveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    private fun warm() {
        val rt = runtime() ?: return
        val voice = rt.voice
        if (!voice.talkHere || !voice.orb(Orb.Warm) || voice.busy || voice.typing) return
        if (voice.phase == VoiceSession.Phase.Off) voice.wakeHere()
        if (voice.orb(Orb.Screen) && speech?.listening != true) rt.lookForVoice()
    }

    private fun talkHere(rt: Runtime) {
        if (rt.voice.phase == VoiceSession.Phase.Off && !rt.voice.wakeHere()) return open()
        talkNow()
    }

    private fun stopAll(rt: Runtime) {
        orb.haptic(HapticFeedbackConstants.CONTEXT_CLICK)
        speech?.cancel()
        rt.stopEverything()
    }

    private fun followUp(
        voice: VoiceSession,
        s: Speech,
        lead: Lead? = null,
    ) {
        if (s.listening || !context.hasPermission(Manifest.permission.RECORD_AUDIO)) {
            lead?.drop()
            return
        }
        s.start(hold = true, quietStop = voice.sendAfter.takeIf { it > 0 } ?: FOLLOW_UP_QUIET_MS, waitStop = FOLLOW_UP_MS, lead = lead, clean = SpokenStop::unnamed, paused = voice::pausedAt) { heard ->
            if (heard.isNotBlank()) said(voice, heard) else voice.heardNothing()
        }
    }

    private fun said(
        voice: VoiceSession,
        heard: String,
    ) {
        voice.type(false)
        voice.askWhenAttached(heard)
    }

    @Composable
    private fun captionFor(
        voice: VoiceSession,
        s: Speech,
    ): String? {
        if (!voice.talkHere || !voice.orb(Orb.Caption)) return null
        val listening = stringResource(R.string.voice_orb_listening)
        val thinking = stringResource(R.string.voice_thinking)
        return when {
            s.listening -> s.text.ifBlank { listening }
            voice.phase == VoiceSession.Phase.Approval -> voice.approvals.firstOrNull()?.label
            voice.busy -> voice.steps.lastOrNull()?.trim()?.ifEmpty { null } ?: thinking
            else -> null
        }
    }

    private val noResults =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) = open()
                }
        }

    @Composable
    private fun Bubble(rt: Runtime) {
        val speaker = rt.speaker
        val speech = remember { Speech(context.applicationContext) { speaker.locale } }
        DisposableEffect(speech) {
            this@FloatingBubble.speech = speech
            onDispose {
                speech.cancel()
                if (this@FloatingBubble.speech === speech) this@FloatingBubble.speech = null
            }
        }
        val voice = rt.voice
        val shownCaption = captionFor(voice, speech)
        SideEffect { captionText = shownCaption }
        LaunchedEffect(shownCaption != null) {
            if (shownCaption == null) return@LaunchedEffect caption.hide()
            captionSize = 0 to 0
            caption.show {
                captionText?.let { text ->
                    OrbCaption(text) { size ->
                        captionSize = size
                        placeCaption()
                    }
                }
            }
        }
        LaunchedEffect(voice) {
            snapshotFlow { speaker.speaking && rt.skydive.state == Skydive.State.Off && !voice.apart && voice.talkHere && voice.orb(Orb.BargeIn) && !speech.listening && !voice.typing }.collect { on ->
                if (on) {
                    barge.start { lead ->
                        voice.listenFirst()
                        followUp(voice, speech, lead)
                    }
                } else {
                    barge.stop()
                }
            }
        }
        LaunchedEffect(voice) {
            var wasBusy = voice.busy
            var pending = false
            var wasAsking = false
            snapshotFlow { Triple(voice.busy, voice.phase == VoiceSession.Phase.Approval, speaker.speaking) }.collect { (busy, asking, speaking) ->
                val finished = wasBusy && !busy
                val asked = asking && !wasAsking
                wasBusy = busy
                wasAsking = asking
                if (!voice.talkHere) {
                    pending = false
                    return@collect
                }
                if (finished && voice.orb(Orb.Brief)) orb.haptic(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK)
                if ((finished || asked) && voice.orb(Orb.FollowUp)) pending = true
                if (pending && !speaking) {
                    pending = false
                    followUp(voice, speech)
                }
            }
        }
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides noResults) {
            val t = rememberTalk(voice, speech) { heard -> said(voice, heard) }
            SideEffect { talk = t }
            WakeAndStop(voice, speech, awake = VoiceActivity.front == null, listen = rememberHandsFree(voice, speech) { heard -> said(voice, heard) })
            LaunchedEffect(t) {
                if (talkWhenShown) {
                    talkWhenShown = false
                    t()
                }
            }
            BubbleOrb(rt.voice, speech, speaker, pressed)
        }
    }

    @Composable
    private fun Bin() {
        PixelBin(overBin, Modifier.padding(bottom = BIN_GAP).size(BubbleSize.BIN))
    }

    private companion object {
        val BIN_GAP = 24.dp
        const val SNAP_MS = 250L
        const val FOLLOW_UP_MS = 5_000L
        const val CAPTION_GAP_DP = 6
        const val FOLLOW_UP_QUIET_MS = 2_000L
    }
}
