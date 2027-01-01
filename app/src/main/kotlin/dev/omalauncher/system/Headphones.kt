package dev.omalauncher.system

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

@MainThread
class Headphones(
    private val context: Context,
    private val picks: () -> Map<String, Boolean>,
) {
    data class Device(
        val name: String,
        val counts: Boolean,
        val connected: Boolean,
    )

    private val audio = context.getSystemService(AudioManager::class.java)

    val seesKinds: Boolean get() = Build.VERSION.SDK_INT < 31 || context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)

    private var focus: AudioFocusRequest? = null

    private var open = false

    val microphoneOpen: Boolean get() = open

    val usage get() = if (open) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT

    @SuppressLint("MissingPermission")
    private fun paired(): List<BluetoothDevice> {
        if (!seesKinds) return emptyList()
        val all = runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices }.getOrNull().orEmpty()
        return all.filter { runCatching { it.bluetoothClass?.majorDeviceClass }.getOrNull() == BluetoothClass.Device.Major.AUDIO_VIDEO }
    }

    @SuppressLint("MissingPermission")
    private fun nameOf(d: BluetoothDevice) = runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() }

    @SuppressLint("MissingPermission")
    private fun kindOf(d: BluetoothDevice) = runCatching { d.bluetoothClass?.deviceClass }.getOrNull()

    private fun counts(
        d: AudioDeviceInfo,
        paired: List<BluetoothDevice>,
    ): Boolean {
        val device = paired.firstOrNull { it.address == d.address } ?: paired.firstOrNull { nameOf(it) == d.productName?.toString() }
        val name = device?.let(::nameOf) ?: d.productName?.toString()
        return counts(d.type, device?.let(::kindOf), name?.let { picks()[it] })
    }

    private fun outputs() = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().toList()

    private var seen = 0L to emptyList<BluetoothDevice>()

    private fun pairedLately(): List<BluetoothDevice> {
        val now = SystemClock.elapsedRealtime()
        if (seen.first == 0L || now - seen.first > LATELY_MS) seen = now to paired()
        return seen.second
    }

    fun inEars(): Boolean {
        val paired = pairedLately()
        val heardFrom = if (Build.VERSION.SDK_INT >= 33) runCatching { audio?.getAudioDevicesForAttributes(speech(usage)) }.getOrNull().orEmpty() else emptyList()
        return if (heardFrom.isNotEmpty()) heardFrom.all { counts(it, paired) } else outputs().any { counts(it, paired) }
    }

    fun devices(): List<Device> {
        val paired = paired()
        val here = outputs().filter { it.type in BLUETOOTH }
        val known = paired.mapNotNull { d -> nameOf(d)?.let { name -> Device(name, counts(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, kindOf(d), picks()[name]), here.any { it.address == d.address || it.productName?.toString() == name }) } }
        val others = here.filter { o -> paired.none { it.address == o.address } }.mapNotNull { o -> o.productName?.toString()?.takeIf { it.isNotBlank() }?.let { Device(it, counts(o, paired), true) } }
        return (known + others).distinctBy { it.name }.sortedByDescending { it.connected }
    }

    fun quietOthers() {
        if (focus != null) return
        val asked = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(speech(AudioAttributes.USAGE_ASSISTANT)).setOnAudioFocusChangeListener {}.build()
        runCatching { audio?.requestAudioFocus(asked) }
        focus = asked
    }

    fun letOthers() {
        focus?.let { runCatching { audio?.abandonAudioFocusRequest(it) } }
        focus = null
    }

    suspend fun openMicrophone(): Boolean {
        val audio = audio ?: return false
        if (open) return true
        if (Build.VERSION.SDK_INT < 31 || audio.mode != AudioManager.MODE_NORMAL) return false
        if (audio.getDevices(AudioManager.GET_DEVICES_INPUTS).any { it.type in WIRED_MICROPHONES }) return false
        val paired = paired()
        val headset = audio.availableCommunicationDevices.firstOrNull { it.type in HEADSETS && counts(it, paired) } ?: return false
        open = true
        runCatching { audio.mode = AudioManager.MODE_IN_COMMUNICATION }
        val set = runCatching { audio.setCommunicationDevice(headset) }.onFailure { Log.w(TAG, "can't use the headset's microphone", it) }.getOrDefault(false)
        val there = set && withTimeoutOrNull(OPENS_MS) { while (audio.communicationDevice?.id != headset.id) delay(STEP_MS) } != null
        if (there) delay(SETTLES_MS)
        if (there && inEars()) return true
        closeMicrophone()
        return false
    }

    fun closeMicrophone() {
        if (!open) return
        open = false
        val audio = audio ?: return
        if (Build.VERSION.SDK_INT >= 31) runCatching { audio.clearCommunicationDevice() }
        runCatching { audio.mode = AudioManager.MODE_NORMAL }
    }

    suspend fun beep() {
        val tone = runCatching { ToneGenerator(if (open) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC, BEEP_LEVEL) }.getOrNull() ?: return
        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_MS)
            delay(BEEP_MS + BEEP_TAIL_MS)
        } finally {
            tone.release()
        }
    }

    private fun speech(usage: Int) = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    companion object {
        private const val TAG = "Headphones"
        private const val OPENS_MS = 2_500L
        private const val SETTLES_MS = 400L
        private const val STEP_MS = 50L
        private const val LATELY_MS = 5_000L
        private const val BEEP_LEVEL = 60
        private const val BEEP_MS = 90
        private const val BEEP_TAIL_MS = 60L

        private val CABLES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val WIRED_MICROPHONES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val HEADSETS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
        private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)
        private val WORN = setOf(BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET)

        internal fun counts(
            type: Int,
            kind: Int?,
            picked: Boolean?,
        ): Boolean =
            when (type) {
                in CABLES, AudioDeviceInfo.TYPE_HEARING_AID -> true
                in BLUETOOTH -> picked ?: (kind in WORN || kind == null && type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                else -> false
            }
    }
}
