package dev.omalauncher.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.WorkerThread
import kotlin.math.max

class LiveAudio internal constructor(
    private val context: Context,
    private val mics: Mics? = null,
    private val turned: (asCall: Boolean) -> Unit = {},
    private val lost: () -> Unit = {},
) {
    private sealed interface Way {
        data class Through(
            val type: Int,
        ) : Way

        data object PhoneMicrophone : Way

        data object PhonesPick : Way
    }

    @Volatile private var otherOut = false

    @Volatile private var way: Way = Way.PhonesPick

    internal val byHeadset: Boolean get() = (way as? Way.Through)?.type in BLUETOOTH

    val asCall: Boolean get() = way != Way.PhoneMicrophone

    private val audio = context.getSystemService(AudioManager::class.java)

    @Volatile private var recording = false

    @Volatile private var mic: Thread? = null

    @Volatile private var track: AudioTrack? = null

    private val queued = java.util.concurrent.LinkedBlockingQueue<ByteArray>()

    @Volatile private var speaker: Thread? = null

    private var oldMode = AudioManager.MODE_NORMAL

    @Volatile private var playedAt = 0L

    val playing get() = queued.isNotEmpty() || SystemClock.uptimeMillis() - playedAt < TAIL_MS

    val inCall get() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_RINGTONE

    val through: String get() = if (way == Way.PhoneMicrophone) "the phone's microphone, sound in the earbuds" else if (Build.VERSION.SDK_INT >= 31) audio.communicationDevice?.let { "${it.productName}, type ${it.type}" } ?: "the phone's own pick" else "the phone's own pick"

    val privately get() = (recording && way == Way.PhoneMicrophone) || Build.VERSION.SDK_INT >= 31 && recording && audio.communicationDevice?.type.let { it != null && it != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && it != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }

    private val attributes get() = AudioAttributes.Builder().setUsage(if (asCall) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setOnAudioFocusChangeListener {}.build()

    private val devices =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = settle()

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = settle()
        }

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start(heard: (ByteArray) -> Unit): Boolean {
        if (!allowed || recording) return false
        oldMode = audio.mode
        runCatching { audio.requestAudioFocus(focus) }
        way = wayNow()
        enter()
        audio.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        track = runCatching { player() }.onFailure { Log.w(TAG, "no audio out", it) }.getOrNull()?.also { it.play() }
        recording = true
        speaker = Thread(::speak, "live-speaker").also { speaker = it }.apply { start() }
        mic = Thread({ listen(heard) }, "live-mic").also { mic = it }.apply { start() }
        return true
    }

    fun settle() {
        if (!recording) return
        val before = way
        way = wayNow()
        enter()
        if ((before == Way.PhoneMicrophone) == (way == Way.PhoneMicrophone)) return
        otherOut = true
        turned(asCall)
    }

    private fun enter() {
        if (way == Way.PhoneMicrophone) {
            if (Build.VERSION.SDK_INT >= 31) runCatching { audio.clearCommunicationDevice() }
            runCatching { audio.mode = oldMode }
            return
        }
        runCatching { audio.mode = AudioManager.MODE_IN_COMMUNICATION }
        route()
    }

    private fun wayNow(): Way {
        if (Build.VERSION.SDK_INT < 31) return Way.PhonesPick
        val type = pick(audio.availableCommunicationDevices.map { it.type }) ?: return Way.PhonesPick
        return if (type in BLUETOOTH && mics?.headset(phoneAtHand(context)) == false) Way.PhoneMicrophone else Way.Through(type)
    }

    fun play(pcm: ByteArray) {
        queued.offer(pcm)
    }

    @WorkerThread
    private fun speak() {
        val me = Thread.currentThread()
        var broken = 0
        while (recording && speaker === me) {
            if (otherOut) {
                otherOut = false
                again()
            }
            val pcm = runCatching { queued.poll(POLL_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull() ?: continue
            val written = runCatching { track?.write(pcm, 0, pcm.size) }.getOrNull() ?: -1
            if (written < 0 && recording && speaker === me && broken++ < MOST_BROKEN) again()
            playedAt = SystemClock.uptimeMillis()
        }
    }

    @WorkerThread
    private fun again() {
        Log.w(TAG, "the voice went quiet, starting it again")
        val old = track
        track = runCatching { player() }.getOrNull()?.also { it.play() }
        runCatching { old?.release() }
    }

    fun flush() {
        queued.clear()
        playedAt = 0
        val t = track ?: return
        runCatching {
            t.pause()
            t.flush()
            t.play()
        }
    }

    fun stop() {
        recording = false
        mic = null
        speaker = null
        queued.clear()
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        audio.unregisterAudioDeviceCallback(devices)
        runCatching { audio.abandonAudioFocusRequest(focus) }
        if (Build.VERSION.SDK_INT >= 31) runCatching { audio.clearCommunicationDevice() } else runCatching { @Suppress("DEPRECATION") audio.isSpeakerphoneOn = false }
        runCatching { audio.mode = oldMode }
    }

    private fun route() {
        if (Build.VERSION.SDK_INT >= 31) {
            val offered = audio.availableCommunicationDevices
            val type = (way as? Way.Through)?.type ?: return
            if (audio.communicationDevice?.type == type) return
            runCatching { audio.setCommunicationDevice(offered.first { it.type == type }) }.onFailure { Log.w(TAG, "can't route the voice", it) }
        } else {
            val headset = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in PREFERRED && it.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = !headset
        }
    }

    private fun player(): AudioTrack {
        val format = AudioFormat.Builder().setSampleRate(LiveProtocol.OUT_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val size = max(AudioTrack.getMinBufferSize(LiveProtocol.OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), LiveProtocol.OUT_RATE)
        return AudioTrack.Builder().setAudioFormat(format).setAudioAttributes(attributes).setBufferSizeInBytes(size).setTransferMode(AudioTrack.MODE_STREAM).build()
    }

    @WorkerThread
    private fun listen(heard: (ByteArray) -> Unit) {
        val me = Thread.currentThread()
        var failures = 0
        while (recording && mic === me) {
            val began = SystemClock.uptimeMillis()
            val mine = way
            record(me, heard)
            if (!recording || mic !== me) return
            if (mine != way) continue
            failures = if (SystemClock.uptimeMillis() - began > WELL_MS) 1 else failures + 1
            if (failures > MOST_BROKEN) return lost()
            Thread.sleep(REOPEN_MS * failures)
        }
    }

    @WorkerThread
    @SuppressLint("MissingPermission")
    private fun record(
        me: Thread,
        heard: (ByteArray) -> Unit,
    ) {
        val mine = way
        if (byHeadset && Build.VERSION.SDK_INT >= 31) {
            val until = SystemClock.uptimeMillis() + OPENS_MS
            while (recording && SystemClock.uptimeMillis() < until && audio.communicationDevice?.type !in BLUETOOTH) Thread.sleep(STEP_MS)
        }
        val size = max(AudioRecord.getMinBufferSize(LiveProtocol.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK * 4)
        val record = runCatching { AudioRecord(if (mine == Way.PhoneMicrophone) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.VOICE_COMMUNICATION, LiveProtocol.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            return
        }
        if (mine == Way.PhoneMicrophone) runCatching { audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let(record::setPreferredDevice) }
        val inEars = mine == Way.PhoneMicrophone || byHeadset
        val echo = runCatching { if (!inEars && AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val noise = runCatching { if (!inEars && NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val chunk = ByteArray(CHUNK)
        try {
            record.startRecording()
            while (recording && mic === me && mine == way) {
                val n = record.read(chunk, 0, chunk.size)
                if (n <= 0) break
                heard(chunk.copyOf(n))
            }
        } catch (e: Exception) {
            Log.w(TAG, "the microphone stopped", e)
        } finally {
            runCatching { record.stop() }
            record.release()
            echo?.release()
            noise?.release()
        }
    }

    companion object {
        private const val TAG = "live-audio"
        private const val CHUNK = 1280
        private const val POLL_MS = 200L
        private const val WELL_MS = 3_000L
        private const val REOPEN_MS = 200L
        private const val MOST_BROKEN = 5
        private const val TAIL_MS = 700L
        private const val OPENS_MS = 2_500L
        private const val STEP_MS = 50L
        private val BLUETOOTH = setOf<Int?>(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
        private val PREFERRED =
            listOf(
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_HEARING_AID,
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            )

        fun pick(offered: List<Int>): Int? = PREFERRED.firstOrNull { it in offered }
    }
}
