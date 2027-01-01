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

    val files = ModelFiles("wakeword", "wakeword", PARTS, ModelSwitch("wakeword"))

    data class Phrase(
        val name: String,
        val said: String,
        val clear: List<String> = emptyList(),
        val close: List<String> = emptyList(),
    ) {
        val own get() = name == OWN

        val word get() = WakeVoices.Word(if (own) "Own-" + said.replace(' ', '-') else name, said)

        val stop
            get() =
                when {
                    own -> said.removePrefix("hey ").removePrefix("okay ").let { WakeVoices.Word("StopOwn-" + it.replace(' ', '-'), "$it, stop") }
                    this == HEY_COMPUTER -> WakeVoices.Word("StopComputer", "computer, stop")
                    else -> WakeVoices.Word("StopOma", "oma, stop")
                }
    }

    private const val OWN = "Own"

    private val HEY_OMA =
        Phrase(
            "HeyOma",
            "hey oma",
            listOf("▁HE Y ▁O MA", "▁HE Y O MA", "▁HE Y ▁OH MA", "▁HE Y ▁OH ▁MA", "▁HE Y OM A", "▁HE Y ▁O ▁MA", "▁HA Y ▁O MA", "▁HI ▁O MA", "▁HI O MA", "▁HI ▁OH MA", "▁HI ▁OH ▁MA", "▁HI OM A", "▁HI ▁O ▁MA", "▁HIGH ▁O MA"),
            listOf("▁HE Y ▁A L MA", "▁HE ▁O MA", "▁HE Y ▁OH ▁MY", "▁HE Y ▁A L MO", "▁HI ▁A L MA", "▁HI ▁OH ▁MY", "▁HIGH ▁OH ▁MA", "▁HI ▁A L MO"),
        )

    private val OKAY_OMA =
        Phrase(
            "OkayOma",
            "okay oma",
            listOf("▁OKAY ▁O MA", "▁O K ▁O MA", "▁OKAY ▁OH MA", "▁O K ▁OH MA", "▁OKAY O MA"),
            listOf("▁OKAY ▁A L MA", "▁O K LA MA", "▁O K ▁A L MA", "▁OKAY ▁OH ▁MY", "▁O K ▁OH ▁MY"),
        )

    private val HEY_COMPUTER = Phrase("HeyComputer", "hey computer", listOf("▁HE Y ▁COMP U TER", "▁HE ▁COMP U TER", "▁HA Y ▁COMP U TER"), listOf("▁THEY ▁COMP U TER", "▁TAKE ▁COMP U TER"))

    val phrases = listOf(HEY_OMA, OKAY_OMA, HEY_COMPUTER)

    fun phrase(
        name: String?,
        said: String?,
    ): Phrase = if (name == OWN) own(said.orEmpty()) ?: HEY_OMA else phrases.firstOrNull { it.name == name } ?: HEY_OMA

    fun own(said: String): Phrase? {
        val words = said.lowercase().replace(NOT_WORDS, " ").trim().split(' ').filter { it.isNotEmpty() }
        if (words.size !in 1..MOST_WORDS || words.sumOf { it.length } < LEAST_LETTERS || words.any { it == "stop" }) return null
        val clean = words.joinToString(" ")
        return phrases.firstOrNull { it.said == clean } ?: Phrase(OWN, clean)
    }

    fun easilyMistaken(phrase: Phrase): Boolean = phrase.own && VOWELS.findAll(phrase.said).count() < LEAST_SYLLABLES

    private val NOT_WORDS = Regex("[^\\p{L}\\p{N}']+")
    private val VOWELS = Regex("[aeiouyà-ÿ]+")
    private const val MOST_WORDS = 4
    private const val LEAST_LETTERS = 4
    private const val LEAST_SYLLABLES = 3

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
