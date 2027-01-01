package dev.omalauncher.voice

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import kotlin.math.log10

enum class MicChoice { Auto, Phone, Headset }

internal fun phoneAtHand(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isInteractive != false && context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true

internal class Mics(
    private val choice: () -> MicChoice,
    private val worn: () -> Boolean = { true },
    private val now: () -> Long,
) {
    @Volatile private var faintAt: Long? = null

    @Volatile var last: String = ""
        private set

    fun headset(phoneAtHand: Boolean): Boolean =
        when (choice()) {
            MicChoice.Phone -> !worn()
            MicChoice.Headset -> true
            MicChoice.Auto -> !worn() || !phoneAtHand || faintAt?.let { now() - it <= FAINT_MS } == true
        }

    fun heard(
        clarity: Float?,
        byHeadset: Boolean,
    ) {
        val db = clarity ?: return
        last = "${if (byHeadset) "the earbuds'" else "the phone's"} microphone, the voice ${db.toInt()} dB over the room"
        if (!byHeadset) faintAt = now().takeIf { db < FAINT_DB }
    }

    companion object {
        const val FAINT_MS = 30 * 60_000L
        const val FAINT_DB = 10f
    }
}

internal class Clarity {
    private var voice = 0.0
    private var voiced = 0
    private var room = 0.0
    private var rooms = 0

    fun add(
        rms: Float,
        speaking: Boolean,
    ) {
        val power = rms.toDouble() * rms
        if (speaking) {
            voice += power
            voiced++
        } else {
            room += power
            rooms++
        }
    }

    fun db(): Float? = if (voiced < LEAST || rooms < LEAST) null else (10 * log10((voice / voiced).coerceAtLeast(SILENCE) / (room / rooms).coerceAtLeast(SILENCE))).toFloat()

    private companion object {
        const val LEAST = 8
        const val SILENCE = 1e-10
    }
}
