package dev.omalauncher.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File

internal object WakeVoices {
    data class Word(
        val key: String,
        val said: String,
    )

    var changes by mutableIntStateOf(0)
        private set

    private fun file(
        context: Context,
        word: Word,
    ) = File(File(context.noBackupFilesDir, "wakevoice"), "${word.key}.bin")

    fun knows(
        context: Context,
        word: Word,
    ) = file(context, word).isFile

    fun load(
        context: Context,
        word: Word,
    ): VoicePrint? = file(context, word).takeIf { it.isFile }?.let(VoicePrint::load)

    fun save(
        context: Context,
        word: Word,
        print: VoicePrint,
    ) {
        print.save(file(context, word))
        changes++
    }

    fun forget(
        context: Context,
        word: Word,
    ) {
        file(context, word).delete()
        changes++
    }
}
