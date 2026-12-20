package dev.omalauncher

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class VoiceLiveAction : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val runtime = (context.applicationContext as? App)?.runtime ?: return
        when (intent.action) {
            REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(TEXT)?.toString()?.trim()
                if (!text.isNullOrEmpty()) runtime.voice.ask(text)
            }
            PAUSE -> runtime.holdScreen(true)
            GO_ON -> runtime.holdScreen(false)
        }
    }

    companion object {
        private const val REPLY = "dev.omalauncher.VOICE_REPLY"
        private const val PAUSE = "dev.omalauncher.VOICE_PAUSE"
        private const val GO_ON = "dev.omalauncher.VOICE_GO_ON"
        private const val TEXT = "text"
        private const val REQUEST = 6110

        private fun intent(
            context: Context,
            action: String,
            mutable: Boolean = false,
        ) = PendingIntent.getBroadcast(
            context,
            REQUEST + action.hashCode() % 100,
            Intent(context, VoiceLiveAction::class.java).setAction(action),
            (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE) or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun actions(
            context: Context,
            held: Boolean,
            screen: Boolean,
        ): List<Notification.Action> {
            val input = RemoteInput.Builder(TEXT).setLabel(context.getString(R.string.agent_reply_hint)).build()
            val reply = Notification.Action.Builder(null, context.getString(R.string.agent_reply), intent(context, REPLY, mutable = true)).addRemoteInput(input).build()
            if (!screen) return listOf(reply)
            val hold =
                if (held) {
                    Notification.Action.Builder(null, context.getString(R.string.live_go_on), intent(context, GO_ON)).build()
                } else {
                    Notification.Action.Builder(null, context.getString(R.string.live_pause), intent(context, PAUSE)).build()
                }
            return listOf(reply, hold)
        }
    }
}
