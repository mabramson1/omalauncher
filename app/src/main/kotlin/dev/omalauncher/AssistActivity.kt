package dev.omalauncher

import android.app.Activity
import android.os.Bundle

class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as? App)?.runtime?.askAboutScreen(afterMs = if (ScreenAgent.on) LEAVE_MS else 0)
        finish()
    }

    private companion object {
        const val LEAVE_MS = 350L
    }
}
