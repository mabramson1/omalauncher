package dev.omalauncher.voice

import android.Manifest
import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.system.hasPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

@MainThread
internal class Dictating(
    private val context: Context,
    private val scope: CoroutineScope,
    private val locale: () -> Locale,
    private val done: () -> Unit,
    private val field: () -> Dictated.Field?,
) {
    enum class Lacks { Microphone, Model }

    private val speech = Speech(context.applicationContext, locale)
    private var scribe: Scribe? = null
    private var following: Job? = null
    private var written = ""

    val listening get() = speech.listening
    val preparing get() = speech.preparing
    val level get() = speech.level
    val error get() = speech.error

    var trying by mutableStateOf("")
        private set

    val lacks: Lacks?
        get() =
            when {
                OwnSpeech.used(context, locale()) == null -> Lacks.Model
                !context.hasPermission(Manifest.permission.RECORD_AUDIO) -> Lacks.Microphone
                else -> null
            }

    fun start() {
        if (listening || lacks != null) return
        val to = field() ?: return
        val mine = scribe ?: Scribe(to).also { scribe = it }
        written = ""
        following =
            scope.launch {
                snapshotFlow { speech.text }.collect { all ->
                    trying = all.removePrefix(written).trim()
                    mine.trying(trying)
                }
            }
        speech.start(hold = true, quietStop = RESTS_MS, waitStop = RESTS_MS, paused = { all -> phrase(mine, all) }) { all ->
            phrase(mine, all)
            ended()
        }
    }

    private fun phrase(
        mine: Scribe,
        all: String,
    ) {
        val said = all.removePrefix(written).trim()
        written = all
        trying = ""
        if (said.isEmpty()) return
        if (mine.said(said) == Dictated.Said.Done) {
            speech.cancel()
            ended()
            done()
        }
    }

    private fun ended() {
        following?.cancel()
        following = null
        trying = ""
    }

    fun stop() = speech.stop()

    fun toggle() = if (listening) stop() else start()

    fun undo() {
        scribe?.undo()
    }

    fun leave() {
        val left = trying
        speech.cancel()
        ended()
        if (left.isNotEmpty()) scribe?.said(left)
        scribe = null
    }

    companion object {
        private const val RESTS_MS = 15_000L

        private val SECRET = setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)

        fun takesWords(info: EditorInfo?): Boolean = info != null && takesWords(info.inputType)

        internal fun takesWords(type: Int): Boolean =
            type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && type and InputType.TYPE_MASK_VARIATION !in SECRET
    }
}
