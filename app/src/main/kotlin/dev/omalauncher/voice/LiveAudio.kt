package dev.omalauncher.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import androidx.annotation.WorkerThread
import kotlin.math.max

class LiveAudio(
    private val context: Context,
) {
    private val audio = context.getSystemService(AudioManager::class.java)

    @Volatile private var recording = false

    private var mic: Thread? = null

    private var track: AudioTrack? = null

    private val queued = java.util.concurrent.LinkedBlockingQueue<ByteArray>()

    private var speaker: Thread? = null

    private var oldMode = AudioManager.MODE_NORMAL

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start(heard: (ByteArray) -> Unit): Boolean {
        if (!allowed || recording) return false
        oldMode = audio.mode
        runCatching { audio.mode = AudioManager.MODE_IN_COMMUNICATION }
        route()
        track = runCatching { player() }.onFailure { Log.w(TAG, "no audio out", it) }.getOrNull()?.also { it.play() }
        recording = true
        speaker = Thread(::speak, "live-speaker").apply { start() }
        mic = Thread({ listen(heard) }, "live-mic").apply { start() }
        return true
    }

    fun play(pcm: ByteArray) {
        queued.offer(pcm)
    }

    @WorkerThread
    private fun speak() {
        while (recording) {
            val pcm = runCatching { queued.poll(POLL_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull() ?: continue
            runCatching { track?.write(pcm, 0, pcm.size) }
        }
    }

    fun flush() {
        queued.clear()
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
        if (Build.VERSION.SDK_INT >= 31) runCatching { audio.clearCommunicationDevice() } else runCatching { @Suppress("DEPRECATION") audio.isSpeakerphoneOn = false }
        runCatching { audio.mode = oldMode }
    }

    private fun route() {
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val headset = outputs.any { it.type in HEADSETS }
        if (headset) return
        if (Build.VERSION.SDK_INT >= 31) {
            audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { runCatching { audio.setCommunicationDevice(it) } }
        } else {
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = true
        }
    }

    private fun player(): AudioTrack {
        val format = AudioFormat.Builder().setSampleRate(LiveProtocol.OUT_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val size = max(AudioTrack.getMinBufferSize(LiveProtocol.OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), LiveProtocol.OUT_RATE)
        return AudioTrack.Builder().setAudioFormat(format).setAudioAttributes(attributes).setBufferSizeInBytes(size).setTransferMode(AudioTrack.MODE_STREAM).build()
    }

    @WorkerThread
    @SuppressLint("MissingPermission")
    private fun listen(heard: (ByteArray) -> Unit) {
        val size = max(AudioRecord.getMinBufferSize(LiveProtocol.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK * 4)
        val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, LiveProtocol.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            recording = false
            return
        }
        val echo = runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val noise = runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val chunk = ByteArray(CHUNK)
        try {
            record.startRecording()
            while (recording) {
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
        private val HEADSETS = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
}
