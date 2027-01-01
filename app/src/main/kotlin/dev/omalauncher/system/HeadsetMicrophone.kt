package dev.omalauncher.system

import android.content.Context
import androidx.annotation.WorkerThread
import dev.omalauncher.voice.Mics
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.phoneAtHand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

internal class HeadsetMicrophone(
    private val context: Context,
    private val headphones: Headphones,
    private val mics: Mics,
    private val tell: (String) -> Unit,
) : Speech.Microphone {
    private var mine = false

    @WorkerThread
    override fun open(): Boolean =
        runBlocking(Dispatchers.Main) {
            if (headphones.microphoneOpen) return@runBlocking true
            if (!mics.headset(phoneAtHand(context))) return@runBlocking false
            headphones.openMicrophone().also { mine = it }
        }

    @WorkerThread
    override fun close() =
        runBlocking(Dispatchers.Main) {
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
