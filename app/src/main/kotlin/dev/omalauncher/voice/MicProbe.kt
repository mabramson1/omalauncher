package dev.omalauncher.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.WorkerThread
import kotlin.math.abs

internal object MicProbe {
    enum class Result { Fine, Busy, Muted }

    @SuppressLint("MissingPermission")
    @WorkerThread
    fun listen(): Result {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), RATE * 4)
        val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, size) }.getOrNull() ?: return Result.Busy
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) return Result.Busy
            runCatching { record.startRecording() }.onFailure { return Result.Busy }
            val chunk = FloatArray(RATE / 10)
            var any = false
            repeat(CHUNKS) {
                val n = record.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (n <= 0) return Result.Busy
                any = any || (0 until n).any { abs(chunk[it]) > 0f }
            }
            val silenced = runCatching { record.activeRecordingConfiguration?.isClientSilenced }.getOrNull() == true
            return if (any && !silenced) Result.Fine else Result.Muted
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private const val RATE = 16_000
    private const val CHUNKS = 6
}
