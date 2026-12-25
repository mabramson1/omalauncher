package dev.omalauncher.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

@MainThread
class BargeIn(
    private val context: Context,
) {
    @Volatile private var running = false

    @Volatile private var thread: Thread? = null

    private val main = Handler(Looper.getMainLooper())

    internal fun start(heard: (Lead) -> Unit) {
        if (running) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        running = true
        Thread({ run(heard) }, "barge-in").also { thread = it }.start()
    }

    fun stop() {
        running = false
        thread = null
    }

    @WorkerThread
    @SuppressLint("MissingPermission")
    private fun run(heard: (Lead) -> Unit) {
        val size = max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), WINDOW * 4 * 4)
        val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, size) }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            running = false
            return
        }
        val echo = runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val noise = runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val model = File(ParakeetModel.dir(context), ParakeetModel.VAD)
        val vad =
            if (model.exists()) {
                runCatching {
                    Vad(null, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = model.path, threshold = VAD_THRESHOLD, minSilenceDuration = 0.3f, minSpeechDuration = 0.25f, windowSize = WINDOW, maxSpeechDuration = 20f), sampleRate = RATE, numThreads = 1))
                }.getOrNull()
            } else {
                null
            }
        val chunk = FloatArray(WINDOW)
        val tail = Tail(RATE * TAIL_S)
        val handing = AtomicBoolean()
        try {
            record.startRecording()
            val began = SystemClock.uptimeMillis()
            var floor = 0f
            var loud = 0L
            var handedAt = 0L
            while ((running && thread === Thread.currentThread()) || (handing.get() && SystemClock.uptimeMillis() - handedAt < HANDING_MS)) {
                val n = record.read(chunk, 0, WINDOW, AudioRecord.READ_BLOCKING)
                if (n <= 0) break
                tail.add(chunk, n)
                if (handedAt > 0) continue
                var sum = 0f
                for (i in 0 until n) sum += chunk[i] * chunk[i]
                val rms = sqrt(sum / n)
                val speech = vad?.let {
                    it.acceptWaveform(chunk)
                    it.isSpeechDetected()
                } ?: true
                if (SystemClock.uptimeMillis() - began < CALIBRATE_MS) {
                    floor = max(floor, rms)
                    continue
                }
                loud = if (speech && rms > max(floor * OVER_ECHO, MIN_RMS)) loud + WINDOW * 1000L / RATE else 0
                if (loud >= HOLD_MS) {
                    handedAt = SystemClock.uptimeMillis()
                    handing.set(true)
                    running = false
                    tail.keep(RATE * SAID_MS / 1000)
                    val lead = Lead(tail) { handing.set(false) }
                    main.post { heard(lead) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "listening over the reply failed", e)
        } finally {
            runCatching { record.stop() }
            record.release()
            echo?.release()
            noise?.release()
            vad?.release()
        }
    }

    companion object {
        private const val TAG = "barge-in"
        private const val RATE = 16000
        private const val WINDOW = 512
        private const val CALIBRATE_MS = 600L
        private const val HOLD_MS = 300L
        private const val OVER_ECHO = 2.5f
        private const val MIN_RMS = 0.02f
        private const val VAD_THRESHOLD = 0.6f
        private const val TAIL_S = 5
        private const val HANDING_MS = 3_000L
        private const val SAID_MS = 700
    }
}
