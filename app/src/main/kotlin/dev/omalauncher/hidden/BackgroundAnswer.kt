package dev.omalauncher.hidden

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import dev.omalauncher.App
import dev.omalauncher.ScreenAgent

class BackgroundAnswer : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val background = (context.applicationContext as? App)?.runtime?.background ?: return
        when (intent.action) {
            YES -> background.answer(Background.YES, intent.identifier)
            ALWAYS -> background.answer(Background.ALWAYS, intent.identifier)
            NO -> background.answer(Background.NO, intent.identifier)
            WORDS -> RemoteInput.getResultsFromIntent(intent)?.getCharSequence(WORDS)?.toString()?.let { background.answer(it, intent.identifier) }
            STOP -> background.stop()
            TAKE -> {
                ScreenAgent.closeShade()
                background.takeOver()
            }
        }
    }

    internal companion object {
        const val YES = "dev.omalauncher.BACKGROUND_YES"
        const val ALWAYS = "dev.omalauncher.BACKGROUND_ALWAYS"
        const val NO = "dev.omalauncher.BACKGROUND_NO"
        const val WORDS = "dev.omalauncher.BACKGROUND_WORDS"
        const val STOP = "dev.omalauncher.BACKGROUND_STOP"
        const val TAKE = "dev.omalauncher.BACKGROUND_TAKE"
    }
}
