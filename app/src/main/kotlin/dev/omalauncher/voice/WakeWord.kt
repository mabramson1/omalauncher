package dev.omalauncher.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

internal class WakeWord(
    private val context: Context,
    private val phrase: WakeWordModel.Phrase,
    private val paused: () -> Boolean,
    private val heard: () -> Unit,
) {
    @Volatile private var running = false

    @Volatile private var record: AudioRecord? = null

    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread(::loop, "wake-word").apply { isDaemon = true }.also { it.start() }
    }

    fun stop() {
        running = false
        release()
        thread?.interrupt()
        thread = null
    }

    fun release() {
        val r = record ?: return
        record = null
        runCatching { r.stop() }
        runCatching { r.release() }
    }

    private fun spotter(): KeywordSpotter {
        val dir = WakeWordModel.dir(context)
        val model =
            OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(encoder = File(dir, WakeWordModel.ENCODER).path, decoder = File(dir, WakeWordModel.DECODER).path, joiner = File(dir, WakeWordModel.JOINER).path),
                tokens = File(dir, WakeWordModel.TOKENS).path,
                numThreads = 1,
                modelType = "zipformer2",
            )
        val config =
            KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
                modelConfig = model,
                keywordsFile = WakeWordModel.keywords(context, phrase).path,
                keywordsScore = SCORE,
                keywordsThreshold = THRESHOLD,
                numTrailingBlanks = 1,
            )
        return KeywordSpotter(config = config)
    }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord? {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), RATE * 4 / 2)
        val r = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, size) }.getOrNull() ?: return null
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return null
        }
        r.startRecording()
        return r
    }

    private fun loop() {
        val spotter =
            runCatching { spotter() }.getOrElse {
                Log.w(TAG, "can't load the wake word model", it)
                running = false
                return
            }
        val stream = spotter.createStream()
        val chunk = FloatArray(RATE / 10)
        try {
            while (running) {
                if (paused()) {
                    release()
                    spotter.reset(stream)
                    Thread.sleep(PAUSED_MS)
                    continue
                }
                val r = record ?: open()?.also { record = it }
                if (r == null) {
                    Thread.sleep(PAUSED_MS)
                    continue
                }
                val n = r.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (n <= 0 || record == null) continue
                stream.acceptWaveform(if (n == chunk.size) chunk else chunk.copyOf(n), RATE)
                while (spotter.isReady(stream)) {
                    spotter.decode(stream)
                    if (spotter.getResult(stream).keyword.isNotBlank()) {
                        spotter.reset(stream)
                        release()
                        heard()
                        Thread.sleep(AFTER_MS)
                        break
                    }
                }
            }
        } catch (_: InterruptedException) {
            running = false
        } finally {
            release()
            stream.release()
            spotter.release()
        }
    }

    private companion object {
        const val TAG = "WakeWord"
        const val RATE = 16_000
        const val SCORE = 1.5f
        const val THRESHOLD = 0.25f
        const val PAUSED_MS = 500L
        const val AFTER_MS = 2_000L
    }
}
