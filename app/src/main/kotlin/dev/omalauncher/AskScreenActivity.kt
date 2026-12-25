package dev.omalauncher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle

class AskScreenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = (application as? App)?.runtime
        if (intent?.getBooleanExtra(EXTRA_STOP, false) == true) runtime?.stopEverything() else runtime?.askAboutScreen(afterMs = if (ScreenAgent.on) LEAVE_MS else 0)
        finish()
    }

    companion object {
        private const val LEAVE_MS = 350L
        private const val EXTRA_STOP = "stop"

        fun stopping(context: Context): Intent = Intent(context, AskScreenActivity::class.java).putExtra(EXTRA_STOP, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
