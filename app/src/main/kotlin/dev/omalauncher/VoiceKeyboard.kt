package dev.omalauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.omalauncher.ui.Landing
import dev.omalauncher.ui.LauncherDirection
import dev.omalauncher.ui.voice.KeyboardKeys
import dev.omalauncher.ui.voice.KeyboardPanel
import dev.omalauncher.voice.Dictated
import dev.omalauncher.voice.Dictating
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

class VoiceKeyboard :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    private val scope = MainScope()
    private val runtime get() = (application as App).runtime

    override val lifecycle: Lifecycle get() = registry

    override val savedStateRegistry get() = saved.savedStateRegistry

    private var words by mutableStateOf(true)

    private var trying = ""

    private val field =
        object : Dictated.Field {
            override fun before(most: Int): String = currentInputConnection?.getTextBeforeCursor(most + trying.length, 0)?.toString().orEmpty().removeSuffix(trying).takeLast(most)

            override fun put(
                words: String,
                cut: Int,
            ) = edit { to ->
                if (cut > 0) {
                    to.setComposingText("", 1)
                    to.deleteSurroundingText(cut, 0)
                }
                to.commitText(words, 1)
                trying = ""
            }

            override fun tries(words: String) {
                if (words == trying) return
                edit { it.setComposingText(words, 1) }
                trying = words
            }
        }

    private fun edit(change: (InputConnection) -> Unit) {
        val to = currentInputConnection ?: return
        to.beginBatchEdit()
        change(to)
        to.endBatchEdit()
    }

    private val dictating by lazy { Dictating(this, scope, { runtime.speaker.locale }, done = ::back) { field } }

    private val keys =
        object : KeyboardKeys {
            override fun back() = this@VoiceKeyboard.back()

            override fun undo() = dictating.undo()

            override fun space() = type(" ")

            override fun delete(word: Boolean) {
                settle()
                if (word) deleteWord() else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }

            override fun enter() {
                settle()
                if (!sendDefaultEditorAction(true)) type("\n")
            }

            override fun settings() {
                runtime.openVoiceSettings(Landing(getString(R.string.voice_recognition), getString(R.string.voice_section_speech)))
            }
        }

    override fun getResources(): Resources = application?.resources ?: super.getResources()

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply { setContent { LauncherDirection { KeyboardPanel(dictating, words, keys) } } }
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(
        info: EditorInfo?,
        restarting: Boolean,
    ) {
        super.onStartInputView(info, restarting)
        registry.currentState = Lifecycle.State.RESUMED
        words = Dictating.takesWords(info)
        if (!restarting) trying = ""
        if (words) dictating.start() else dictating.leave()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        dictating.leave()
        registry.currentState = Lifecycle.State.CREATED
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        super.onDestroy()
        dictating.leave()
        scope.cancel()
        registry.currentState = Lifecycle.State.DESTROYED
    }

    private fun settle() {
        if (trying.isEmpty()) return
        currentInputConnection?.finishComposingText()
        trying = ""
    }

    private fun type(text: String) {
        settle()
        currentInputConnection?.commitText(text, 1)
    }

    private fun deleteWord() {
        val before = currentInputConnection?.getTextBeforeCursor(MOST_LETTERS, 0)?.toString().orEmpty()
        val cut = before.length - before.trimEnd().dropLastWhile { !it.isWhitespace() }.length
        if (cut > 0) currentInputConnection?.deleteSurroundingText(cut, 0)
    }

    private fun back() {
        dictating.leave()
        if (!switchToPreviousInputMethod()) getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    companion object {
        private const val MOST_LETTERS = 64

        private fun component(context: Context) = ComponentName(context, VoiceKeyboard::class.java)

        fun offered(context: Context): Boolean = runCatching { context.packageManager.getServiceInfo(component(context), PackageManager.MATCH_DISABLED_COMPONENTS) }.isSuccess

        fun on(context: Context): Boolean = context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        @MainThread
        fun turn(
            context: Context,
            on: Boolean,
        ) = context.packageManager.setComponentEnabledSetting(component(context), if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)

        fun allowed(context: Context): Boolean = context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.component == component(context) }

        fun typing(context: Context): Boolean = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.let(ComponentName::unflattenFromString) == component(context)
    }
}
