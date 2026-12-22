package dev.omalauncher

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.annotation.MainThread
import dev.omalauncher.voice.Lead
import dev.omalauncher.voice.Quick
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.SpokenStop
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.time.LocalTime

@MainThread
internal class LockedVoice(
    private val context: Context,
    private val runtime: Runtime,
) {
    private val scope = MainScope()

    private val speech by lazy { Speech(context.applicationContext) { runtime.speaker.locale } }

    fun woken(lead: Lead) {
        if (speech.listening) return lead.drop()
        tick()
        val mustBeCalled = speech.keepsLead
        speech.start(hold = true, quietStop = QUIET_MS, waitStop = WAIT_MS, lead = lead, clean = { if (mustBeCalled) SpokenStop.afterTheCall(it, lead.names).orEmpty() else SpokenStop.unnamed(it) }) { heard -> if (heard.isNotBlank()) carryOut(heard) }
    }

    private fun carryOut(said: String) {
        runtime.voice.log.note("asked while locked")
        if (SpokenStop.matches(said)) {
            tick()
            return runtime.stopEverything()
        }
        val q = Quick.read(said, LocalTime.now())
        if (q?.harmless != true) return runtime.speaker.speak(context.getString(R.string.locked_unlock_first))
        scope.launch {
            val did = runCatching { runtime.quickPhone.does(q, locked = true) }.getOrNull() ?: return@launch runtime.speaker.speak(context.getString(R.string.locked_could_not))
            tick()
            did.aloud?.let(runtime.speaker::speak)
        }
    }

    private fun tick() {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        val effect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK) else VibrationEffect.createOneShot(TICK_MS, VibrationEffect.DEFAULT_AMPLITUDE)
        runCatching { vibrator.vibrate(effect) }
    }

    private companion object {
        const val QUIET_MS = 1_200L
        const val WAIT_MS = 6_000L
        const val TICK_MS = 20L
    }
}
