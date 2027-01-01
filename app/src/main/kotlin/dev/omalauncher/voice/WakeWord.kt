package dev.omalauncher.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.util.Locale
import kotlin.math.abs

internal class WakeWord(
    private val context: Context,
    private val phrase: WakeWordModel.Phrase,
    private val print: VoicePrint?,
    private val stopPrint: VoicePrint?,
    private val onlyMe: Boolean,
    private val events: Events,
) {
    enum class State { Listening, Resting, NoMicrophone, Muted, Broken }

    interface Events {
        fun paused(): Boolean

        fun working(): Boolean

        fun state(state: State)

        fun woken(lead: Lead)

        fun stopped()

        fun almost()
    }

    @Volatile private var running = false

    @Volatile private var record: AudioRecord? = null

    @Volatile private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        Thread(::keepGoing, "wake-word").apply { isDaemon = true }.also { thread = it }.start()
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

    private inner class Ear(
        name: String,
        lines: List<String>,
    ) {
        private val spotter = spotter(WakeWordModel.keywords(context, name, lines))
        private val stream: OnlineStream = spotter.createStream()

        fun hears(samples: FloatArray): String? {
            stream.acceptWaveform(samples, RATE)
            while (spotter.isReady(stream)) {
                spotter.decode(stream)
                val keyword = spotter.getResult(stream).keyword
                if (keyword.isNotBlank()) {
                    spotter.reset(stream)
                    return keyword
                }
            }
            return null
        }

        fun reset() = spotter.reset(stream)

        fun release() {
            stream.release()
            spotter.release()
        }
    }

    private fun spotter(keywords: File): KeywordSpotter {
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
                maxActivePaths = PATHS,
                keywordsFile = keywords.path,
                keywordsScore = SCORE,
                keywordsThreshold = THRESHOLD,
                numTrailingBlanks = 1,
            )
        return KeywordSpotter(config = config)
    }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord? {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), RATE * 4 * BUFFER_S)
        val r = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, size) }.getOrNull() ?: return null
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return null
        }
        r.startRecording()
        return r
    }

    private fun keepGoing() {
        var failures = 0
        while (running) {
            val began = SystemClock.elapsedRealtime()
            try {
                loop()
            } catch (_: InterruptedException) {
                return
            } catch (e: Exception) {
                Log.w(TAG, "the wake word stopped, starting it again", e)
            }
            if (!running) return
            failures = if (SystemClock.elapsedRealtime() - began > WELL_MS) 1 else failures + 1
            if (failures > MOST_FAILURES) {
                running = false
                return events.state(State.Broken)
            }
            try {
                Thread.sleep(PAUSED_MS shl failures)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun loop() {
        val wake =
            runCatching { if (phrase.own) null else Ear("wake", WakeWordModel.lines(phrase)) }.getOrElse {
                Log.w(TAG, "can't load the wake word model", it)
                running = false
                events.state(State.Broken)
                return
            }
        var stop: Ear? = null
        val checked = OwnSpeech.used(context, Locale.getDefault()) != null
        val mine = print?.let { VoicePrint.Matcher(it, checked) }
        val myStop = stopPrint?.let { VoicePrint.Matcher(it, checked) }
        val speaker = if (onlyMe && print?.voice != null) runCatching { SpeakerCheck(context) }.onFailure { Log.w(TAG, "can't tell voices apart", it) }.getOrNull() else null
        val bursts = if (checked) Bursts() else null
        var stopAt = 0L
        var stopAgainAt = 0L
        val gain = Gain()
        val tail = Tail(RATE * TAIL_S)
        val chunk = FloatArray(CHUNK)
        var wokenAt = 0L
        val names = print?.heardAs.orEmpty() + if (phrase.own) listOf(phrase.said) else emptyList()
        var toLive = false
        var closeAt = 0L
        var againAt = 0L
        var handing = false
        var restingSince = 0L
        try {
            while (running) {
                if (!handing && events.paused()) {
                    release()
                    wake?.reset()
                    stop?.reset()
                    mine?.reset()
                    myStop?.reset()
                    bursts?.reset()
                    stopAt = 0
                    tail.take()
                    wokenAt = 0
                    closeAt = 0
                    if (restingSince == 0L) restingSince = SystemClock.elapsedRealtime()
                    if (SystemClock.elapsedRealtime() - restingSince > LETS_GO_MS) giveBack()
                    events.state(State.Resting)
                    Thread.sleep(PAUSED_MS)
                    continue
                }
                restingSince = 0
                val r = record ?: if (handing) null else open()?.also { record = it }
                if (r == null) {
                    if (handing) {
                        handing = false
                        Thread.sleep(AFTER_MS)
                    } else {
                        events.state(State.NoMicrophone)
                        Thread.sleep(PAUSED_MS)
                    }
                    continue
                }
                val n = r.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (n < 0 && record != null) {
                    release()
                    Thread.sleep(PAUSED_MS)
                }
                if (n <= 0 || record == null) continue
                tail.add(chunk, n)
                val now = SystemClock.elapsedRealtime()
                if (handing) {
                    if (now - wokenAt > HANDING_MS) release()
                    continue
                }
                events.state(if (runCatching { r.activeRecordingConfiguration?.isClientSilenced }.getOrNull() == true) State.Muted else State.Listening)
                val raw = if (n == chunk.size) chunk else chunk.copyOf(n)
                val own = mine?.hears(raw)?.takeIf { now >= againAt }
                val ownStop = myStop?.hears(raw)?.takeIf { now >= stopAgainAt }
                val samples = gain.level(raw)
                val working = events.working()
                val part = bursts?.hears(raw, working)
                if (part != null && wokenAt == 0L) {
                    val said = textOf(tail.last(part))
                    val rest = SpokenStop.afterTheCall(said, names)
                    if (working && now >= stopAgainAt && (SpokenStop.sounds(said) || (rest != null && SpokenStop.matches(rest)))) {
                        stopAt = 0
                        stopAgainAt = now + AGAIN_MS
                        wake?.reset()
                        events.stopped()
                        continue
                    }
                    if (now >= againAt && (SpokenStop.callsLive(said) || SpokenStop.calls(said, names))) {
                        toLive = SpokenStop.callsLive(said)
                        wokenAt = now - STOP_FOLLOWS_MS
                        closeAt = 0
                        tail.keep(part)
                    }
                }
                if (working || wokenAt > 0) {
                    val ear = stop ?: Ear("stop", WakeWordModel.stopLines()).also { stop = it }
                    if (stopAt == 0L && ownStop == VoicePrint.Matcher.Match.Close) stopAt = now
                    var told = ear.hears(samples) != null || ownStop == VoicePrint.Matcher.Match.Sure
                    if (!told && stopAt > 0 && now - stopAt >= REST_MS) {
                        stopAt = 0
                        stopAgainAt = now + AGAIN_MS
                        told = hears(tail.copy().let { it.copyOfRange(maxOf(0, it.size - RATE * 2), it.size) }, SpokenStop::mentions)
                    }
                    if (told) {
                        stopAt = 0
                        stopAgainAt = now + AGAIN_MS
                        wake?.reset()
                        wokenAt = 0
                        events.stopped()
                        continue
                    }
                }
                if (closeAt == 0L && wokenAt == 0L) {
                    toLive = false
                    when (wake?.hears(samples)) {
                        null -> Unit
                        WakeWordModel.CLOSE -> closeAt = now
                        else -> wokenAt = now
                    }
                    if (wokenAt == 0L && own == VoicePrint.Matcher.Match.Sure) wokenAt = now
                    if (wokenAt == 0L && closeAt == 0L && own == VoicePrint.Matcher.Match.Close) closeAt = now
                    if (closeAt > 0 || wokenAt > 0) tail.keep(RATE * SAID_MS / 1000)
                }
                if (closeAt > 0 && now - closeAt >= REST_MS) {
                    closeAt = 0
                    againAt = now + AGAIN_MS
                    if (hears(tail.copy()) { SpokenStop.afterTheCall(it, names) != null }) wokenAt = now else events.almost()
                }
                if (wokenAt != 0L && (!working || now - wokenAt >= STOP_FOLLOWS_MS)) {
                    if (speaker != null && !itsMe(speaker, tail.copy())) {
                        wokenAt = 0
                        againAt = now + AGAIN_MS
                        wake?.reset()
                        events.almost()
                        continue
                    }
                    handing = true
                    wokenAt = now
                    wake?.reset()
                    againAt = now + AGAIN_MS
                    bursts?.reset()
                    events.woken(Lead(tail, called = true, if (toLive) names + LIVE_NAMES else names, toLive, ::release))
                }
                if (handing) stop?.reset()
            }
        } catch (_: InterruptedException) {
            running = false
        } finally {
            release()
            wake?.release()
            stop?.release()
            speaker?.release()
            giveBack()
        }
    }

    private fun itsMe(
        speaker: SpeakerCheck,
        samples: FloatArray,
    ): Boolean {
        val voice = print?.voice ?: return true
        val heard = runCatching { speaker.voiceIn(samples) }.onFailure { Log.w(TAG, "can't tell whose voice it is", it) }.getOrNull() ?: return true
        return SpeakerCheck.alike(voice, heard) >= SpeakerCheck.SAME
    }

    private fun hears(
        samples: FloatArray,
        means: (String) -> Boolean,
    ): Boolean {
        if (OwnSpeech.used(context, Locale.getDefault()) == null) return false
        return means(textOf(samples))
    }

    private var recognizer: Pair<SpeechModel, OfflineRecognizer>? = null

    private fun borrowed(): OfflineRecognizer {
        val model = checkNotNull(OwnSpeech.used(context, Locale.getDefault())) { "no recognizer" }
        recognizer?.takeIf { it.first == model }?.let { return it.second }
        giveBack()
        return OwnRecognizer.borrow(context, model).also { recognizer = model to it }
    }

    private fun textOf(samples: FloatArray): String =
        runCatching { OwnRecognizer.textOf(borrowed(), samples) }
            .onFailure { Log.w(TAG, "can't check what was said", it) }
            .getOrDefault("")

    private fun giveBack() {
        val (model, _) = recognizer ?: return
        recognizer = null
        OwnRecognizer.giveBack(model)
    }

    internal class Gain(
        private val fade: Float = FADE,
    ) {
        private var peak = TARGET

        fun level(samples: FloatArray): FloatArray {
            var loudest = 0f
            for (s in samples) if (abs(s) > loudest) loudest = abs(s)
            peak = maxOf(loudest, peak * fade, FLOOR)
            val by = (TARGET / peak).coerceIn(1f, MOST)
            return if (by == 1f) samples else FloatArray(samples.size) { samples[it] * by }
        }

        private companion object {
            const val TARGET = 0.1f
            const val FADE = 0.985f
            const val FLOOR = 0.0005f
            const val MOST = 10f
        }
    }

    private companion object {
        const val TAG = "WakeWord"
        val LIVE_NAMES = listOf("hey skydive", "hi skydive", "high skydive", "okay skydive")
        const val RATE = 16_000
        const val CHUNK = RATE / 10
        const val PATHS = 12
        const val BUFFER_S = 5
        const val SCORE = 1.5f
        const val THRESHOLD = 0.2f
        const val REST_MS = 300L
        const val AGAIN_MS = 1_000L
        const val PAUSED_MS = 500L
        const val WELL_MS = 60_000L
        const val MOST_FAILURES = 6
        const val AFTER_MS = 1_000L
        const val HANDING_MS = 6_000L
        const val STOP_FOLLOWS_MS = 900L
        const val SAID_MS = 1_600
        const val LETS_GO_MS = 30_000L
        const val TAIL_S = 9
    }
}
