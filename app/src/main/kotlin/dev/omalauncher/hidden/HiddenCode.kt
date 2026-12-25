package dev.omalauncher.hidden

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import dev.omalauncher.App
import dev.omalauncher.HiddenTestActivity
import dev.omalauncher.R

class HiddenCode : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE)?.toString() ?: return
        (context.applicationContext as? App)?.runtime?.hiddenTest?.entered(typed)
    }

    internal companion object {
        private const val CODE = "code"
        private const val CHANNEL = "hidden-screen"
        private const val ID = 6300

        private fun manager(context: Context) =
            context.getSystemService(NotificationManager::class.java).also {
                it.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.hidden_title), NotificationManager.IMPORTANCE_HIGH))
            }

        private fun page(context: Context) =
            PendingIntent.getActivity(context, ID, Intent(context, HiddenTestActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun builder(
            context: Context,
            text: Int,
        ) = Notification
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.hidden_title))
            .setContentText(context.getString(text))
            .setStyle(Notification.BigTextStyle().bigText(context.getString(text)))

        fun ask(
            context: Context,
            wrong: Boolean,
        ) {
            val back = PendingIntent.getBroadcast(context, ID, Intent(context, HiddenCode::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val input = RemoteInput.Builder(CODE).setLabel(context.getString(R.string.hidden_code_hint)).build()
            val enter = Notification.Action.Builder(null, context.getString(R.string.hidden_code_enter), back).addRemoteInput(input).build()
            manager(context).notify(ID, builder(context, if (wrong) R.string.hidden_code_again else R.string.hidden_code_ask).addAction(enter).setOngoing(true).build())
        }

        fun done(context: Context) = manager(context).notify(ID, builder(context, R.string.hidden_code_done).setContentIntent(page(context)).setAutoCancel(true).build())

        fun finished(
            context: Context,
            good: Boolean,
        ) = manager(context).notify(ID + 1, builder(context, if (good) R.string.hidden_finished_good else R.string.hidden_finished_some).setContentIntent(page(context)).setAutoCancel(true).build())

        fun away(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}
