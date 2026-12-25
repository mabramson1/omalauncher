package dev.omalauncher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle

class AskScreenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = (application as? App)?.runtime
        if (intent?.getBooleanExtra(EXTRA_STOP, false) == true) runtime?.stopEverything() else runtime?.assist()
        finish()
    }

    enum class Answer {
        AlreadyListening,
        Skydive,
        OrbAfterLooking,
        OrbAtOnce,
        ;

        companion object {
            fun to(
                live: Boolean,
                locked: Boolean?,
                skydiveFirst: Boolean,
            ) = when {
                live -> AlreadyListening
                locked != false -> OrbAtOnce
                skydiveFirst -> Skydive
                else -> OrbAfterLooking
            }
        }
    }

    companion object {
        private const val EXTRA_STOP = "stop"

        fun stopping(context: Context): Intent = Intent(context, AskScreenActivity::class.java).putExtra(EXTRA_STOP, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
