package dev.omalauncher.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlin.math.sqrt

internal class WakeLesson(
    private val context: Context,
    private val word: WakeVoices.Word,
    private val done: () -> Unit,
) {
    enum class Step { Listening, Again, Different, Saving, NoMicrophone, Failed }

    var step by mutableStateOf(Step.Listening)
        private set

    var taken by mutableIntStateOf(0)
        private set

    var level by mutableFloatStateOf(0f)
        private set

    @Volatile private var running = false

    private val main = Handler(Looper.getMainLooper())

    @MainThread
    fun start() {
        running = true
        Thread(::run, "wake-lesson").start()
    }

    fun cancel() {
        running = false
    }

    private fun show(
        now: Step,
        count: Int = taken,
    ) = main.post {
        step = now
        taken = count
    }

    private fun run() {
        try {
            val said = listen() ?: return
            show(Step.Saving, said.size)
            WakeVoices.save(context, word, VoicePrint(said.map { it.first }, names(said.map { it.second }), voice(said.map { it.second })))
            main.post(done)
        } catch (e: Exception) {
            Log.w(TAG, "the lesson failed", e)
            show(Step.Failed)
        }
    }

    @SuppressLint("MissingPermission")
    private fun listen(): List<Pair<Array<FloatArray>, FloatArray>>? {
        val size = maxOf(AudioRecord.getMinBufferSize(VoicePrint.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), VoicePrint.RATE * 4 * BUFFER_S)
        val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VoicePrint.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, size) }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            show(Step.NoMicrophone)
            return null
        }
        val takes = Takes()
        val good = ArrayList<Pair<Array<FloatArray>, FloatArray>>()
        var odd = 0
        try {
            record.startRecording()
            val chunk = FloatArray(Takes.CHUNK)
            while (running && good.size < VoicePrint.TAKES) {
                val n = record.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (n <= 0) continue
                val one = takes.add(chunk.copyOf(n))
                val loud = takes.loudness
                main.post { level = loud }
                val samples = one ?: continue
                val take = VoicePrint.Sound().run {
                    add(samples)
                    take()
                }
                if (take == null) {
                    show(Step.Again, good.size)
                } else if (good.isNotEmpty() && good.minOf { VoicePrint.apart(it.first, take) } > UNLIKE) {
                    if (++odd >= FRESH_START) {
                        good.clear()
                        good += take to samples
                        odd = 0
                    }
                    show(Step.Different, good.size)
                } else {
                    odd = 0
                    good += take to samples
                    show(Step.Listening, good.size)
                }
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
        return good.takeIf { running }
    }

    private fun voice(said: List<FloatArray>): FloatArray? {
        if (!SpeakerModel.files.downloaded(context)) return null
        return runCatching {
            val check = SpeakerCheck(context)
            try {
                SpeakerCheck.together(said.mapNotNull(check::voiceIn))
            } finally {
                check.release()
            }
        }.onFailure { Log.w(TAG, "can't learn whose voice it is", it) }.getOrNull()
    }

    private fun names(said: List<FloatArray>): List<String> {
        val model = OwnSpeech.used(context, Locale.getDefault()) ?: return emptyList()
        return runCatching {
            val recognizer = OwnRecognizer.borrow(context, model)
            try {
                SpokenStop.names(said.map { OwnRecognizer.textOf(recognizer, it) })
            } finally {
                OwnRecognizer.giveBack(model)
            }
        }.onFailure { Log.w(TAG, "can't tell how it's spelled", it) }.getOrDefault(emptyList())
    }

    internal class Takes {
        private val before = ArrayDeque<FloatArray>()
        private val now = ArrayList<FloatArray>()
        private var floor = 0f
        private var loud = 0
        private var quiet = 0

        var loudness = 0f
            private set

        fun add(chunk: FloatArray): FloatArray? {
            var sum = 0f
            for (v in chunk) sum += v * v
            val rms = sqrt(sum / chunk.size)
            floor = if (floor == 0f || rms < floor) rms else floor * RISE
            val speech = rms > maxOf(floor * OVER, FAINT)
            loudness = (rms / FULL).coerceIn(0f, 1f)
            if (now.isEmpty() && !speech) {
                before += chunk
                while (before.size > LEAD_IN) before.removeFirst()
                return null
            }
            now += chunk
            if (speech) {
                loud++
                quiet = 0
            } else {
                quiet++
            }
            if (quiet < ENDS && now.size < LONGEST) return null
            val whole = (before + now).let { all -> FloatArray(all.sumOf { it.size }).also { out -> all.fold(0) { at, c -> c.copyInto(out, at); at + c.size } } }
            val short = loud < SHORTEST
            before.clear()
            before += now.takeLast(ENDS)
            now.clear()
            loud = 0
            quiet = 0
            return whole.takeUnless { short }
        }

        companion object {
            const val CHUNK = 1_600
            private const val RISE = 1.02f
            private const val OVER = 3f
            private const val FAINT = 0.002f
            private const val FULL = 0.15f
            private const val LEAD_IN = 8
            private const val ENDS = 6
            private const val SHORTEST = 3
            private const val LONGEST = 30
        }
    }

    private companion object {
        const val TAG = "WakeLesson"
        const val BUFFER_S = 2
        const val UNLIKE = 0.6f
        const val FRESH_START = 2
    }
}
