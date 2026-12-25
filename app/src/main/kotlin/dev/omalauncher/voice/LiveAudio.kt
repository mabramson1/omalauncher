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

class LiveAudio(
    private val context: Context,
    private val lost: () -> Unit = {},
) {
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

    val through: String get() = if (Build.VERSION.SDK_INT >= 31) audio.communicationDevice?.let { "${it.productName}, type ${it.type}" } ?: "the phone's own pick" else "the phone's own pick"

    val privately get() = Build.VERSION.SDK_INT >= 31 && recording && audio.communicationDevice?.type.let { it != null && it != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && it != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setOnAudioFocusChangeListener {}.build()

    private val devices =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = route()

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = route()
        }

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start(heard: (ByteArray) -> Unit): Boolean {
        if (!allowed || recording) return false
        oldMode = audio.mode
        runCatching { audio.requestAudioFocus(focus) }
        runCatching { audio.mode = AudioManager.MODE_IN_COMMUNICATION }
        route()
        audio.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        track = runCatching { player() }.onFailure { Log.w(TAG, "no audio out", it) }.getOrNull()?.also { it.play() }
        recording = true
        speaker = Thread(::speak, "live-speaker").also { speaker = it }.apply { start() }
        mic = Thread({ listen(heard) }, "live-mic").also { mic = it }.apply { start() }
        return true
    }

    fun settle() {
        if (!recording) return
        runCatching { audio.mode = AudioManager.MODE_IN_COMMUNICATION }
        route()
    }

    fun play(pcm: ByteArray) {
        queued.offer(pcm)
    }

    @WorkerThread
    private fun speak() {
        val me = Thread.currentThread()
        var broken = 0
        while (recording && speaker === me) {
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
            val type = pick(offered.map { it.type }) ?: return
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
            record(me, heard)
            if (!recording || mic !== me) return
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
        val size = max(AudioRecord.getMinBufferSize(LiveProtocol.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK * 4)
        val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, LiveProtocol.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            return
        }
        val echo = runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val noise = runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val chunk = ByteArray(CHUNK)
        try {
            record.startRecording()
            while (recording && mic === me) {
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
