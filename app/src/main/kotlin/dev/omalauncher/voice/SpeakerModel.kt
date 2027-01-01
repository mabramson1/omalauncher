package dev.omalauncher.voice

import android.content.Context
import androidx.annotation.WorkerThread
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

internal object SpeakerModel {
    private const val MODEL = "3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"

    val files =
        ModelFiles(
            "speaker",
            "speaker",
            listOf(ModelFiles.Part(MODEL, "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/$MODEL", 29_596_979, "98daf9bcf1c8abf3db374fec4c27a5eda7c58705bb3f180d057b085a72a88bb5")),
            ModelSwitch("speaker"),
        )

    fun file(context: Context) = File(files.dir(context), MODEL)
}

@WorkerThread
internal class SpeakerCheck(
    context: Context,
) {
    private val extractor = SpeakerEmbeddingExtractor(config = SpeakerEmbeddingExtractorConfig(model = SpeakerModel.file(context).path))

    fun voiceIn(samples: FloatArray): FloatArray? {
        val stream = extractor.createStream()
        try {
            stream.acceptWaveform(leveled(samples), VoicePrint.RATE)
            stream.inputFinished()
            return if (extractor.isReady(stream)) unit(extractor.compute(stream)) else null
        } finally {
            stream.release()
        }
    }

    fun release() = extractor.release()

    companion object {
        const val SAME = 0.44f
        private const val PEAK = 0.1f

        fun leveled(samples: FloatArray): FloatArray {
            val loudest = samples.maxOfOrNull { abs(it) } ?: 0f
            return if (loudest == 0f) samples else FloatArray(samples.size) { samples[it] * PEAK / loudest }
        }

        fun unit(v: FloatArray): FloatArray {
            val length = sqrt(v.fold(0f) { sum, x -> sum + x * x })
            return if (length == 0f) v else FloatArray(v.size) { v[it] / length }
        }

        fun together(voices: List<FloatArray>): FloatArray? {
            val first = voices.firstOrNull() ?: return null
            return unit(FloatArray(first.size) { i -> voices.fold(0f) { sum, v -> sum + v[i] } })
        }

        fun alike(
            a: FloatArray,
            b: FloatArray,
        ): Float = if (a.size != b.size) -1f else a.indices.fold(0f) { sum, i -> sum + a[i] * b[i] }
    }
}
