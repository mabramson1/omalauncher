package dev.omalauncher.voice

import dev.omalauncher.speed.Tuned
import dev.omalauncher.speed.HeavyWork
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Supertonic reads plain text itself; sherpa-onnx 2 dropped eSpeak, which Piper and Kokoro voices need to read anything
 * but the words in their lexicons. Supertonic makes a text whole before any of it can play (about a third of its length
 * on a Pixel 9a). The model takes about 150 MB in memory.
 */
internal class SherpaVoice(
    private val context: Context,
    private val chunk: () -> Unit,
    private val done: () -> Unit,
    private val failed: () -> Unit,
    private val gemini: GeminiVoice,
    private val unread: (String, String) -> Unit,
) {
    private class Job(
        val text: String,
        val language: String,
        val rate: Float,
        val voice: Int,
        val generation: Int,
        val last: Boolean,
        val quick: Boolean = false,
        val first: Boolean = false,
        val online: String? = null,
    )

    @Volatile private var pace = UNMEASURED

    private val queue = LinkedBlockingQueue<Job>()

    @Volatile private var generation = 0

    private var thread: Thread? = null

    private var loaded: OfflineTts? = null

    @Volatile private var track: AudioTrack? = null

    @Volatile var usage = AudioAttributes.USAGE_ASSISTANT

    private var trackUsage = usage

    @Volatile private var playing = -1

    fun warmUp() {
        queue += Job("", "", 1f, 0, generation, last = false)
        ensure()
    }

    fun say(
        text: String,
        language: String,
        rate: Float,
        voice: Int,
        online: String? = null,
    ) {
        val now = generation
        val starts = queue.none { it.text.isNotEmpty() } && pieces.none { it.generation == now } && playing != now
        val parts = if (online == null) parts(text, starts, if (pace < BRISK) FIRST_BRISK else FIRST) else listOf(text).filter { it.any(Char::isLetterOrDigit) }
        // Nothing to say: done at once, or Voice waits for it.
        if (parts.isEmpty()) return done()
        parts.forEachIndexed { i, part -> queue += Job(part, language, rate, voice, now, last = i == parts.lastIndex, quick = starts && i == 0 && pace >= BRISK, first = starts && i == 0, online = online) }
        ensure()
    }

    fun stop() {
        generation++
        queue.clear()
        track?.let {
            runCatching {
                it.pause()
                it.flush()
            }
        }
    }

    @Synchronized
    private fun ensure() {
        if (thread != null) return
        thread = Thread(::run, "supertonic").apply { start() }
        Thread(::play, "supertonic-play").start()
    }

    private fun run() {
        while (true) {
            val job = queue.poll(IDLE_MIN, TimeUnit.MINUTES)
            if (job == null || !SupertonicModel.files.downloaded(context)) letGo()
            if (job == null) continue
            var rate = 0
            var jobs = 1
            try {
                if (job.generation == generation && job.online != null) {
                    val more = generateSequence { queue.peek()?.takeIf { it.online != null && it.generation == job.generation }?.also { queue.poll() } }.take(TOGETHER - 1).toList()
                    jobs += more.size
                    rate = readOnline(job, more)
                } else if (job.generation == generation) {
                    rate = read(job)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "reading failed", e)
                if (job.text.isNotEmpty() && job.generation == generation) failed()
            }
            if (job.last) repeat(jobs) { pieces += Piece(null, rate, job.generation) }
        }
    }

    private fun readOnline(
        job: Job,
        more: List<Job>,
    ): Int {
        val voice = checkNotNull(job.online)
        var any = false
        try {
            gemini.read((listOf(job) + more).joinToString(" ") { it.text }, voice, { job.generation == generation }) { samples ->
                any = true
                pieces += Piece(samples, GeminiVoice.RATE, job.generation, job.rate)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Gemini didn't read it", e)
            if (any || job.generation != generation) return GeminiVoice.RATE
            val why = e.message.orEmpty()
            if (!SupertonicModel.files.downloaded(context) || !SupertonicModel.speaks(job.language)) {
                for (j in listOf(job) + more) unread(j.text, why)
                return GeminiVoice.RATE
            }
            unread("", why)
            return (listOf(job) + more).map(::read).last()
        }
        return GeminiVoice.RATE
    }

    private fun letGo() {
        val tts = loaded ?: return
        loaded = null
        runCatching { tts.release() }
        Log.i(TAG, "model let go")
    }

    private fun load(): OfflineTts {
        loaded?.let { return it }
        // A missing or half-deleted file can abort the process in the native code, not throw.
        check(SupertonicModel.files.downloaded(context)) { "Supertonic isn't downloaded" }
        val began = SystemClock.elapsedRealtime()
        val tts = open(context, Tuned.threads(context, HeavyWork.Speaking))
        Log.i(TAG, "loaded in ${SystemClock.elapsedRealtime() - began} ms")
        loaded = tts
        return tts
    }

    private fun read(job: Job): Int {
        val tts = load()
        val rate = tts.sampleRate()
        if (job.text.isEmpty()) return rate
        val began = SystemClock.elapsedRealtime()
        val audio =
            tts.generateWithConfigAndCallback(
                job.text,
                // Supertonic's own speed above 1 makes a short sentence silent ("Got it." at 1.5x is 0.9 s of nothing) and
                // cuts longer ones short.
                GenerationConfig(sid = job.voice, speed = spoken(job.rate).first, numSteps = if (job.quick || pace > KEEPS_UP) QUICK_STEPS else if (pace < BRISK && !job.first) FINE_STEPS else STEPS, extra = mapOf("lang" to job.language)),
                // A class, not a lambda: sherpa's JNI calls invoke([F)Ljava/lang/Integer;, which a desugared lambda lacks.
                callback =
                    object : (FloatArray) -> Int {
                        // The whole text comes in one call; the audio is taken from the result. 0 stops it.
                        override fun invoke(samples: FloatArray): Int = if (job.generation == generation) 1 else 0
                    },
            )
        val samples = trim(audio.samples, rate, ends(job.text))
        if (job.generation == generation && samples.isNotEmpty()) pieces += Piece(samples, rate, job.generation, spoken(job.rate).second)
        val took = SystemClock.elapsedRealtime() - began
        val lasts = samples.size * 1000L / rate
        if (!job.quick && job.generation == generation && lasts > MEASURED_MS) pace = paced(pace, took.toFloat() / lasts)
        Log.i(TAG, "${job.text.length} characters: $lasts ms of speech in $took ms")
        return rate
    }

    private fun track(rate: Int): AudioTrack {
        val usage = usage
        track?.let { if (it.sampleRate == rate && trackUsage == usage) return it else close() }
        trackUsage = usage
        // Room for Android to speed it up: with only the minimum, a speed above 1 is refused as out of range.
        val size = maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4, rate)
        return AudioTrack
            .Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
            .setBufferSizeInBytes(size)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { track = it }
    }

    private class Piece(
        val samples: FloatArray?,
        val rate: Int,
        val generation: Int,
        val speed: Float = 1f,
    )

    private val pieces = LinkedBlockingQueue<Piece>()

    private var written = 0L

    /**
     * A reply gets a stream of its own, the way Android's engine does it, and starts with a little silence while the
     * speaker wakes.
     */
    private fun play() {
        while (true) {
            val piece = pieces.take()
            val samples = piece.samples
            if (samples == null) {
                try {
                    val out = track
                    if (out != null && piece.generation == generation) {
                        drain(out, piece)
                        if (pieces.isEmpty() && queue.none { it.text.isNotEmpty() }) close()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "playing failed", e)
                    close()
                } finally {
                    if (piece.generation == generation) done()
                }
                continue
            }
            if (piece.generation != generation) continue
            try {
                write(samples, piece)
            } catch (e: Exception) {
                Log.w(TAG, "playing failed", e)
                failed()
                close()
            }
        }
    }

    private fun write(
        samples: FloatArray,
        piece: Piece,
    ) {
        track?.takeIf { it.sampleRate != piece.rate && it.playState == AudioTrack.PLAYSTATE_PLAYING }?.let { drain(it, piece) }
        val out = track(piece.rate)
        playing = piece.generation
        if (out.playState != AudioTrack.PLAYSTATE_PLAYING) {
            out.play()
            written = 0
            runCatching { out.playbackParams = PlaybackParams().setSpeed(piece.speed).setPitch(1f) }.onFailure { Log.w(TAG, "can't play at ${piece.speed}x", it) }
            val lead = FloatArray(piece.rate * LEAD_MS / 1000)
            out.write(lead, 0, lead.size, AudioTrack.WRITE_BLOCKING)
            written += lead.size
        }
        val step = piece.rate / 4
        var at = 0
        while (at < samples.size && piece.generation == generation) {
            val n = out.write(samples, at, minOf(step, samples.size - at), AudioTrack.WRITE_BLOCKING)
            // An error code: the stream is gone (stopped, its output went away).
            if (n <= 0) break
            at += n
            written += n
            chunk()
        }
    }

    private fun drain(
        out: AudioTrack,
        piece: Piece,
    ) {
        val until = SystemClock.elapsedRealtime() + 1500
        while (piece.generation == generation && SystemClock.elapsedRealtime() < until && (out.playbackHeadPosition.toLong() and 0xffffffffL) < written) SystemClock.sleep(20)
    }

    private fun close() {
        val out = track ?: return
        track = null
        playing = -1
        runCatching { out.stop() }
        runCatching { out.release() }
    }

    companion object {
        private const val TAG = "supertonic"

        fun open(
            context: Context,
            threads: Int,
        ): OfflineTts {
            val dir = SupertonicModel.dir(context)

            fun f(name: String) = File(dir, name).path
            val config =
                OfflineTtsModelConfig(
                    supertonic =
                        OfflineTtsSupertonicModelConfig(
                            durationPredictor = f("duration_predictor.int8.onnx"),
                            textEncoder = f("text_encoder.int8.onnx"),
                            vectorEstimator = f("vector_estimator.int8.onnx"),
                            vocoder = f("vocoder.int8.onnx"),
                            ttsJson = f("tts.json"),
                            unicodeIndexer = f("unicode_indexer.bin"),
                            voiceStyle = f("voice.bin"),
                        ),
                    numThreads = threads,
                )
            return OfflineTts(null, OfflineTtsConfig(model = config))
        }

        fun say(
            tts: OfflineTts,
            text: String,
        ): Long = tts.generateWithConfig(text, GenerationConfig(sid = 0, speed = 1f, numSteps = STEPS, extra = mapOf("lang" to "en"))).samples.size * 1000L / tts.sampleRate()

        /** Denoising steps: more sound better and take longer; 5 is Supertonic's own default. */
        private const val STEPS = 8
        private const val QUICK_STEPS = 5
        private const val FINE_STEPS = 12

        private const val UNMEASURED = 0.35f
        private const val BRISK = 0.2f
        private const val TOGETHER = 4

        fun paced(
            before: Float,
            now: Float,
        ): Float =
            when {
                before > KEEPS_UP -> if (now > KEEPS_UP / 2) KEEPS_UP + 0.01f else now
                before < BRISK -> if (now < BRISK * FINE_STEPS / STEPS * FINE_MARGIN) before else BRISK
                else -> now
            }

        private const val MEASURED_MS = 1_000L
        private const val KEEPS_UP = 0.7f
        private const val FINE_MARGIN = 1.2f

        private const val ITS_WORDS_A_MINUTE = 210f
        private const val OUR_WORDS_A_MINUTE = 172f

        fun spoken(rate: Float): Pair<Float, Float> {
            val wanted = rate * OUR_WORDS_A_MINUTE / ITS_WORDS_A_MINUTE
            val own = minOf(wanted, 1f)
            return own to wanted / own
        }

        /** Silence ahead of a reply, while the speaker wakes up. */
        private const val LEAD_MS = 300

        private const val IDLE_MIN = 5L

        const val MOST = 200

        const val FIRST = 80
        const val FIRST_BRISK = 130
        const val FIRST_MIN = 30

        private val SENTENCE_END = setOf('.', '!', '?', '…', '。', '！', '？')
        private val PAUSES = setOf(',', ';', ':', '–', '—', '，', '；', '：', '、')

        /** Supertonic reads a text without letters or digits ("...", emoji) as babble or silence. */
        fun parts(
            text: String,
            first: Boolean,
            longest: Int = FIRST,
        ): List<String> {
            if (text.none(Char::isLetterOrDigit)) return emptyList()
            val parts = ArrayList<String>()
            var rest = text.trim()
            if (first && rest.length > longest) {
                val cut = (FIRST_MIN until minOf(rest.length - 1, MOST)).firstOrNull { rest[it] in PAUSES && rest[it + 1].isWhitespace() }
                if (cut != null) {
                    parts += rest.substring(0, cut + 1)
                    rest = rest.substring(cut + 1).trim()
                }
            }
            while (rest.length > MOST) {
                val window = rest.substring(0, MOST)
                val cut =
                    window.indexOfLast { it in PAUSES || it in SENTENCE_END }.takeIf { it >= MOST / 2 }?.plus(1)
                        ?: window.lastIndexOf(' ').takeIf { it >= MOST / 2 }
                        ?: MOST
                parts += rest.substring(0, cut).trim()
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) parts += rest
            return parts.filter { it.any(Char::isLetterOrDigit) }
        }

        fun ends(text: String) = text.trimEnd().lastOrNull()?.let { it in SENTENCE_END } ?: false

        private const val QUIET = 0.01f

        /** Supertonic puts silence around a text: about 0.35 s before, 0.5 s after. */
        fun trim(
            samples: FloatArray,
            rate: Int,
            sentence: Boolean,
        ): FloatArray {
            val start = samples.indexOfFirst { abs(it) > QUIET }
            if (start < 0) return FloatArray(0)
            val end = samples.indexOfLast { abs(it) > QUIET } + 1
            val from = maxOf(0, start - rate * BEFORE_MS / 1000)
            val to = minOf(samples.size, end + rate * (if (sentence) AFTER_SENTENCE_MS else AFTER_PAUSE_MS) / 1000)
            return samples.copyOfRange(from, to)
        }

        private const val BEFORE_MS = 40
        private const val AFTER_PAUSE_MS = 150
        private const val AFTER_SENTENCE_MS = 300
    }
}
