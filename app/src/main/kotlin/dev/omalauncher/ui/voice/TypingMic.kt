package dev.omalauncher.ui.voice

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.graphics.Rect
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.VoiceKeyboard
import dev.omalauncher.system.ScreenReader
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.Landing
import dev.omalauncher.ui.Overlay
import dev.omalauncher.voice.Dictated
import dev.omalauncher.voice.Dictating
import kotlinx.coroutines.CoroutineScope
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class InputWatch(
    service: AccessibilityService,
    private val changed: () -> Unit,
) : InputMethod(service) {
    override fun onStartInput(
        attribute: EditorInfo,
        restarting: Boolean,
    ) = changed()

    override fun onFinishInput() = changed()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@MainThread
internal class TypingMic(
    private val service: AccessibilityService,
    private val reader: ScreenReader,
    private val scope: CoroutineScope,
    private val host: () -> Runtime?,
) {
    private val chip = Overlay(service, movable = true, onTouch = ::touch)
    private val caption = Overlay(service, movable = true, passThrough = true)
    private var captionSize = 0 to 0
    private val density = service.resources.displayMetrics.density
    private val side = (SIDE * density).roundToInt()
    private val slop = ViewConfiguration.get(service).scaledTouchSlop

    private var across = 1f
    private var above = (ABOVE * density).roundToInt()
    private var keyboard = Rect()
    private var x = 0
    private var y = 0
    private var from: FloatArray? = null
    private var dragging = false

    private val input get() = service.inputMethod?.takeIf { it.currentInputStarted }

    private val field =
        object : Dictated.Field {
            override fun before(most: Int): String =
                input?.currentInputConnection?.getSurroundingText(most, 0, 0)?.let { it.text.toString().take(it.selectionStart.coerceAtLeast(0)).takeLast(most) }.orEmpty()

            override fun put(
                words: String,
                cut: Int,
            ) {
                val to = input?.currentInputConnection ?: return
                val cursor = if (cut > 0) to.getSurroundingText(1, 0, 0)?.takeIf { it.offset >= 0 }?.let { it.offset + it.selectionEnd } else null
                if (cursor != null && cursor >= cut) to.setSelection(cursor - cut, cursor) else if (cut > 0) to.deleteSurroundingText(cut, 0)
                if (words.isNotEmpty() || cursor != null) to.commitText(words, 1, null)
            }

            override fun tries(words: String) = Unit
        }

    private val dictating = Dictating(service, scope, { host()?.speaker?.locale ?: Locale.getDefault() }, done = {}) { field }

    fun look(wanted: Boolean) {
        val area = if (wanted && takesWords()) reader.keyboardArea() else null
        if (area == null) return hide()
        keyboard = area
        if (!chip.shown) chip.show { Chip() }
        if (!dragging) settle()
    }

    private fun takesWords(): Boolean {
        val info = input?.currentInputEditorInfo ?: return false
        return info.packageName != service.packageName && Dictating.takesWords(info) && !VoiceKeyboard.typing(service)
    }

    private fun hide() {
        dictating.leave()
        from = null
        dragging = false
        caption.hide()
        chip.hide()
    }

    fun destroy() {
        hide()
        chip.destroy()
        caption.destroy()
    }

    private fun settle() {
        val wide = service.resources.displayMetrics.widthPixels - side
        move((across * wide).roundToInt(), keyboard.top - side - above)
    }

    private fun move(
        nx: Int,
        ny: Int,
    ) {
        x = nx.coerceIn(0, (service.resources.displayMetrics.widthPixels - side).coerceAtLeast(0))
        y = ny.coerceAtLeast(0)
        chip.place(x, y)
        placeCaption()
    }

    private fun placeCaption() {
        val (w, h) = captionSize
        if (w == 0) return
        val gap = (GAP * density).roundToInt()
        val right = x + side / 2 > service.resources.displayMetrics.widthPixels / 2
        caption.place(if (right) x - gap - w else x + side + gap, y + (side - h) / 2)
    }

    private fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                from = floatArrayOf(e.rawX, e.rawY, x.toFloat(), y.toFloat())
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val (rawX, rawY, startX, startY) = from ?: return true
                if (!dragging && hypot(e.rawX - rawX, e.rawY - rawY) > slop) dragging = true
                if (dragging) move((startX + e.rawX - rawX).roundToInt(), (startY + e.rawY - rawY).roundToInt())
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) keep() else if (from != null) tap()
                from = null
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                from = null
                dragging = false
                settle()
            }
        }
        return true
    }

    private fun keep() {
        across = x.toFloat() / (service.resources.displayMetrics.widthPixels - side).coerceAtLeast(1)
        above = keyboard.top - side - y
    }

    private fun tap() {
        chip.haptic(HapticFeedbackConstants.CONTEXT_CLICK)
        if (dictating.lacks == null) return dictating.toggle()
        host()?.openVoiceSettings(Landing(service.getString(R.string.voice_recognition), service.getString(R.string.voice_section_speech)))
    }

    @Composable
    private fun Chip() {
        val on = dictating.listening
        val label = stringResource(if (on) R.string.voice_keyboard_stop else R.string.voice_keyboard_talk)
        LaunchedEffect(on) {
            if (!on) return@LaunchedEffect caption.hide()
            captionSize = 0 to 0
            caption.show {
                OrbCaption(dictating.trying.ifEmpty { stringResource(R.string.voice_keyboard_listening) }) { size ->
                    captionSize = size
                    placeCaption()
                }
            }
        }
        Box(
            Modifier
                .size(SIDE.dp)
                .clip(CircleShape)
                .background(Palette.background.copy(alpha = 0.9f))
                .background(if (on) Palette.accent.copy(alpha = 0.2f + 0.5f * dictating.level) else Palette.accent.copy(alpha = 0f))
                .border(if (on) 2.dp else 1.dp, if (on) Palette.accent else Palette.muted, CircleShape)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { MicIcon(if (on) Palette.foreground else Palette.accent) }
    }

    private companion object {
        const val SIDE = 44
        const val ABOVE = 76
        const val GAP = 6
    }
}
