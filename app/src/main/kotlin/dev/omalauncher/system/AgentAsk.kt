package dev.omalauncher.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import dev.omalauncher.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

object AgentAsk {
    private const val CHANNEL = "agent-ask"
    private const val TAG = "agent-ask"
    private const val ALLOW = "allow"
    private val ids = AtomicInteger()

    suspend fun ask(
        context: Context,
        what: String,
        timeoutMs: Long,
    ): Boolean? {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return null
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.linux_ask_channel), NotificationManager.IMPORTANCE_HIGH))
        if (nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return null
        val id = ids.incrementAndGet()
        val action = "${context.packageName}.AGENT_ASK.$id"
        val answer = CompletableDeferred<Boolean>()
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    c: Context,
                    intent: Intent,
                ) {
                    answer.complete(intent.getBooleanExtra(ALLOW, false))
                }
            }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)

        fun reply(allow: Boolean) =
            PendingIntent.getBroadcast(context, id * 2 + (if (allow) 1 else 0), Intent(action).setPackage(context.packageName).putExtra(ALLOW, allow), PendingIntent.FLAG_IMMUTABLE)
        val allow =
            Notification.Action
                .Builder(null, context.getString(R.string.linux_ask_allow), reply(true))
                // Android 12+ can ask for the phone to be unlocked before a notification's action runs.
                .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAuthenticationRequired(true) }
                .build()
        val n =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.linux_ask_title))
                .setContentText(what)
                .setStyle(Notification.BigTextStyle().bigText(what))
                .addAction(allow)
                .addAction(Notification.Action.Builder(null, context.getString(R.string.linux_ask_deny), reply(false)).build())
                .setDeleteIntent(reply(false))
                .setTimeoutAfter(timeoutMs)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build()
        nm.notify(TAG, id, n)
        return try {
            withTimeoutOrNull(timeoutMs) { answer.await() } ?: false
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
            nm.cancel(TAG, id)
        }
    }
}
