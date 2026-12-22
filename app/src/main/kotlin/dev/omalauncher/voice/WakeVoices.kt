package dev.omalauncher.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File

internal object WakeVoices {
    var changes by mutableIntStateOf(0)
        private set

    private fun file(
        context: Context,
        phrase: WakeWordModel.Phrase,
    ) = File(File(context.noBackupFilesDir, "wakevoice"), "${phrase.name}.bin")

    fun knows(
        context: Context,
        phrase: WakeWordModel.Phrase,
    ) = file(context, phrase).isFile

    fun load(
        context: Context,
        phrase: WakeWordModel.Phrase,
    ): VoicePrint? = file(context, phrase).takeIf { it.isFile }?.let(VoicePrint::load)

    fun save(
        context: Context,
        phrase: WakeWordModel.Phrase,
        print: VoicePrint,
    ) {
        print.save(file(context, phrase))
        changes++
    }

    fun forget(
        context: Context,
        phrase: WakeWordModel.Phrase,
    ) {
        file(context, phrase).delete()
        changes++
    }
}
