package dev.omalauncher.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

@MainThread
internal class Ears(
    private val context: Context,
    private val certain: (text: String, paused: Boolean) -> Boolean = { _, _ -> false },
    private val hurry: () -> Boolean = { false },
    private val began: () -> Unit = {},
    private val paused: (text: String) -> Unit = {},
    private val clear: (Float?) -> Unit = {},
    private val heard: (text: String, saidAt: Long, goesOn: Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var queue = LinkedBlockingQueue<ByteArray>(MAX_QUEUED)

    @Volatile private var thread: Thread? = null

    @Volatile var ready = false
        private set

    @Volatile var speaking = false
        private set

    fun start(): Boolean {
        if (thread != null) return true
        val model = OwnSpeech.used(context, Locale.getDefault()) ?: return false
        queue = LinkedBlockingQueue(MAX_QUEUED)
        Thread({ run(model) }, "skydive-ears").also { thread = it }.start()
        return true
    }

    fun feed(pcm: ByteArray) {
        if (thread != null) queue.offer(pcm)
    }

    @Volatile private var said: Clarity? = null

    fun stop() {
        said?.let { clear(it.db()) }
        said = null
        thread = null
        ready = false
        speaking = false
        queue.clear()
    }

    @WorkerThread
    private fun run(model: SpeechModel) {
        val me = Thread.currentThread()
        try {
            listen(me, model, queue)
        } catch (e: Exception) {
            Log.w(TAG, "instant commands stopped listening", e)
        } finally {
            OwnRecognizer.giveBack(model)
            if (thread === me) {
                thread = null
                ready = false
                speaking = false
            }
        }
    }

    @WorkerThread
    private fun listen(
        me: Thread,
        model: SpeechModel,
        queue: LinkedBlockingQueue<ByteArray>,
    ) {
        val recognizer = OwnRecognizer.borrow(context, model)
        val vad = Vad(null, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = model.vad(context).path, threshold = 0.5f, minSilenceDuration = PAUSE_S, minSpeechDuration = 0.12f, windowSize = WINDOW, maxSpeechDuration = 20f), sampleRate = RATE, numThreads = 1))
        try {
            ready = thread === me
            val window = FloatArray(WINDOW)
            var filled = 0
            val phrase = FloatArray(MAX_PHRASE)
            var length = 0
            val dip = Dip()
            val gain = WakeWord.Gain(LEVEL_FADE)
            var guess: String? = null
            var acted: String? = null
            var parted = false
            var spokenFor = 0
            val clarity = Clarity()
            said = clarity
            while (thread === me) {
                val pcm = queue.poll(POLL_MS, TimeUnit.MILLISECONDS) ?: continue
                for (i in 0 until pcm.size / 2) {
                    window[filled++] = ((pcm[i * 2].toInt() and 0xff) or (pcm[i * 2 + 1].toInt() shl 8)) / 32768f
                    if (filled < WINDOW) continue
                    filled = 0
                    vad.acceptWaveform(gain.level(window))
                    if (length + WINDOW > MAX_PHRASE) {
                        if (speaking) {
                            parted = true
                            val text = OwnRecognizer.textOf(recognizer, phrase.copyOf(length))
                            val at = SystemClock.uptimeMillis()
                            if (text.isNotBlank()) main.post { if (thread === me) heard(text, at, true) }
                            length = 0
                        } else {
                            System.arraycopy(phrase, length - KEEP, phrase, 0, KEEP)
                            length = KEEP
                        }
                        guess = null
                    }
                    System.arraycopy(window, 0, phrase, length, WINDOW)
                    length += WINDOW
                    if (vad.isSpeechDetected()) {
                        if (!speaking) main.post { if (thread === me) began() }
                        speaking = true
                    }
                    val pausing = dip.add(window)
                    if (speaking) spokenFor++ else spokenFor = 0
                    clarity.add(pausing.rms, speaking)
                    if (!pausing.quiet) guess = null
                    if (speaking && pausing.just && length > LONG_PHRASE) {
                        parted = true
                        val text = OwnRecognizer.textOf(recognizer, phrase.copyOf(length))
                        val at = SystemClock.uptimeMillis() - DIP_MS
                        if (text.isNotBlank()) main.post { if (thread === me) heard(text, at, true) }
                        length = 0
                        guess = null
                        continue
                    }
                    val listens = speaking && acted == null && spokenFor >= GUESS_FROM
                    val short = spokenFor <= GUESS_TO
                    if (listens && (pausing.just || (short && spokenFor % HURRY_EVERY == 0 && hurry()))) {
                        val text = OwnRecognizer.textOf(recognizer, phrase.copyOf(length))
                        if (pausing.quiet) guess = text
                        if (short && text.isNotBlank() && certain(text, pausing.quiet)) {
                            acted = text
                            val at = SystemClock.uptimeMillis() - DIP_MS
                            main.post { if (thread === me) heard(text, at, false) }
                        } else if (pausing.quiet && text.isNotBlank()) {
                            main.post { if (thread === me) paused(text) }
                        }
                    }
                    if (!speaking && length > KEEP) {
                        System.arraycopy(phrase, length - KEEP, phrase, 0, KEEP)
                        length = KEEP
                    }
                    if (vad.empty()) continue
                    while (!vad.empty()) vad.pop()
                    val saidAt = SystemClock.uptimeMillis() - (PAUSE_S * 1000).toLong()
                    val text = guess ?: OwnRecognizer.textOf(recognizer, phrase.copyOf(length))
                    val again = acted?.let { sameWords(it, text) } == true
                    guess = null
                    acted = null
                    spokenFor = 0
                    length = 0
                    speaking = false
                    val ends = parted
                    parted = false
                    if ((text.isNotBlank() || ends) && !again) main.post { if (thread === me) heard(text, saidAt, false) }
                }
            }
        } finally {
            vad.release()
        }
    }

    internal class Dip {
        class Now(
            val quiet: Boolean,
            val just: Boolean,
            val rms: Float,
        )

        private var peak = 0f
        private var low = 0

        fun add(window: FloatArray): Now {
            var sum = 0f
            for (v in window) sum += v * v
            val rms = sqrt(sum / window.size)
            peak = maxOf(rms, peak * FADE)
            low = if (rms < peak * QUIET) low + 1 else 0
            return Now(low >= WINDOWS, low == WINDOWS, rms)
        }

        private companion object {
            const val FADE = 0.995f
            const val QUIET = 0.15f
            const val WINDOWS = 4
        }
    }

    companion object {
        internal fun sameWords(
            a: String,
            b: String,
        ): Boolean = a.filter(Char::isLetterOrDigit).equals(b.filter(Char::isLetterOrDigit), ignoreCase = true)

        private const val LEVEL_FADE = 0.995f
        private const val GUESS_FROM = 9
        private const val GUESS_TO = 80
        private const val HURRY_EVERY = 10
        private const val DIP_MS = 128L
        private const val TAG = "skydive"
        private const val RATE = 16_000
        private const val WINDOW = 512
        private const val PAUSE_S = 0.25f
        private const val KEEP = RATE / 2 / WINDOW * WINDOW
        private const val LONG_PHRASE = RATE * 6 / WINDOW * WINDOW
        private const val MAX_PHRASE = RATE * 15 / WINDOW * WINDOW
        private const val MAX_QUEUED = 200
        private const val POLL_MS = 200L
    }
}
