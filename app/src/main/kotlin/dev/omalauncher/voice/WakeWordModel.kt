package dev.omalauncher.voice

import android.content.Context
import dev.omalauncher.voice.ModelFiles.Part
import java.io.File

internal object WakeWordModel {
    private const val HF = "https://huggingface.co/mobilebytesensei/sherpa-onnx-kws-zipformer-gigaspeech-3.3M/resolve/e8ca74a794ce66e38a100e7c60c0214189ff4100"
    const val ENCODER = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val DECODER = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx"
    const val JOINER = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val TOKENS = "tokens.txt"

    private val PARTS =
        listOf(
            Part(ENCODER, "$HF/$ENCODER", 4_807_159, "1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678"),
            Part(DECODER, "$HF/$DECODER", 1_063_189, "f61ebd3eed3773a44d088d53dfae92dbb6aec4839f4dcaee2d402414741663a3"),
            Part(JOINER, "$HF/$JOINER", 163_380, "eae9da0c7e1e6c6a3f4cc42d167899c388f6c6701b94cb96320e4f55df79624c"),
            Part(TOKENS, "$HF/$TOKENS", 5_006, "fd2ded4050a55d2b1578870ba8697d02371980217806b7558bd0a5cc60f3ba53"),
        )

    val files = ModelFiles("wakeword", "wakeword", PARTS, pref = "wakeword")

    enum class Phrase(
        val said: String,
        val clear: List<String>,
        val close: List<String>,
    ) {
        HeyOma(
            "hey oma",
            listOf("▁HE Y ▁O MA", "▁HE Y O MA", "▁HE Y ▁OH MA", "▁HE Y ▁OH ▁MA", "▁HE Y OM A", "▁HE Y ▁O ▁MA", "▁HA Y ▁O MA"),
            listOf("▁HE Y ▁A L MA", "▁HE ▁O MA", "▁HE Y ▁OH ▁MY", "▁HE Y ▁A L MO"),
        ),
        OkayOma(
            "okay oma",
            listOf("▁OKAY ▁O MA", "▁O K ▁O MA", "▁OKAY ▁OH MA", "▁O K ▁OH MA", "▁OKAY O MA"),
            listOf("▁OKAY ▁A L MA", "▁O K LA MA", "▁O K ▁A L MA", "▁OKAY ▁OH ▁MY", "▁O K ▁OH ▁MY"),
        ),
        HeyComputer("hey computer", listOf("▁HE Y ▁COMP U TER", "▁HE ▁COMP U TER", "▁HA Y ▁COMP U TER"), listOf("▁THEY ▁COMP U TER", "▁TAKE ▁COMP U TER")),
        ;

        val word get() = WakeVoices.Word(name, said)

        val stop get() = if (this == HeyComputer) WakeVoices.Word("StopComputer", "computer, stop") else WakeVoices.Word("StopOma", "oma, stop")
    }

    const val CLEAR = "clear"
    const val CLOSE = "close"

    private val OMAS = listOf("▁O MA", "▁OH MA", "▁OH ▁MY", "▁A L MA", "O MA")

    val STOPS = (OMAS + listOf("▁MA", "▁MY", "▁COMP U TER")).map { "$it ▁ST O P" } + OMAS.map { "▁ST O P $it" }

    fun dir(context: Context) = files.dir(context)

    fun keywords(
        context: Context,
        name: String,
        lines: List<String>,
    ): File = File(dir(context), "keywords-$name.txt").apply { writeText(lines.joinToString("") { "$it\n" }) }

    fun lines(phrase: Phrase): List<String> = phrase.clear.map { "$it :1.5 #0.2 @$CLEAR" } + phrase.close.map { "$it :2.0 #0.15 @$CLOSE" }

    fun stopLines(): List<String> = STOPS.map { "$it :2.0 #0.15 @$CLEAR" }
}
