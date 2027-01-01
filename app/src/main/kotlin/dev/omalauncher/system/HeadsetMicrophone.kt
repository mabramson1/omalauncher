package dev.omalauncher.system

import android.content.Context
import androidx.annotation.WorkerThread
import dev.omalauncher.voice.Mics
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.phoneAtHand
import kotlinx.coroutines.runBlocking

internal class HeadsetMicrophone(
    private val context: Context,
    private val headphones: Headphones,
    private val mics: Mics,
    private val tell: (String) -> Unit,
) : Speech.Microphone {
    private var mine = false

    @WorkerThread
    override fun open(): Boolean {
        if (headphones.microphoneOpen) return true
        if (!mics.headset(phoneAtHand(context))) return false
        mine = runBlocking { headphones.openMicrophone() }
        return mine
    }

    @WorkerThread
    override fun close() {
        if (mine) headphones.closeMicrophone()
        mine = false
    }

    override fun heard(
        clarity: Float?,
        byHeadset: Boolean,
    ) {
        mics.heard(clarity, byHeadset)
        if (clarity != null) tell("heard through ${mics.last}")
    }
}
