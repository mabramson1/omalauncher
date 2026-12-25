package dev.omalauncher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.MainThread
import dev.omalauncher.voice.VoiceSession

class AskOverActivity : AssistActivity() {
    override fun create(savedInstanceState: Bundle?) {
        super.create(savedInstanceState)
        if (!isFinishing) look()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!isFinishing) look()
    }

    private fun look() {
        val look = pending ?: return
        pending = null
        val voice = host.voice
        if (voice.phase == VoiceSession.Phase.Off) voice.openedAnew(look) else voice.lookAt(look)
    }

    companion object {
        private var pending: VoiceSession.Look? = null

        @MainThread
        fun asking(
            context: Context,
            look: VoiceSession.Look?,
        ): Intent {
            pending = look
            return Intent(context, AskOverActivity::class.java)
        }
    }
}
