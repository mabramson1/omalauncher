package dev.omalauncher.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.omalauncher.App
import dev.omalauncher.R
import dev.omalauncher.linux.AgentHeadless
import dev.omalauncher.linux.ShellResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

class BackgroundAgents(
    private val context: Context,
    private val scope: CoroutineScope,
    private val agent: () -> Pair<String, String>?,
    private val prompt: (String) -> String,
    private val shell: suspend (String, Int) -> ShellResult,
    private val fallback: (String) -> Unit,
    private val live: () -> Boolean = { false },
) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val ids = AtomicInteger(BASE_ID)

    val thinker: String? get() = agent()?.takeIf { AgentHeadless.thought(it.first, "") != null }?.second

    suspend fun think(question: String): String? {
        val command = agent()?.let { AgentHeadless.thought(it.first, question) } ?: return null
        val r = shell("cd ~ && $command", THINK_SECONDS)
        return r.out.trim().ifEmpty { r.err.trim() }.ifEmpty { null }?.take(MAX_TEXT)
    }

    fun run(
        ask: String,
        continuing: Boolean = false,
        id: Int = ids.incrementAndGet(),
    ) {
        val (bin, name) = agent() ?: return fallback(ask)
        val command = AgentHeadless.command(bin, prompt(ask), continuing) ?: return fallback(ask)
        channel()
        post(id, name, ask, context.getString(R.string.agent_thinking), working = true)
        scope.launch {
            val result = runCatching { shell("cd ~ && $command", SECONDS) }
            val text =
                result.fold(
                    { r -> (r.out.trim().ifEmpty { r.err.trim() }).ifEmpty { context.getString(R.string.agent_no_answer) } },
                    { e ->
                        Log.w(TAG, "background agent failed", e)
                        context.getString(R.string.agent_failed, e.message ?: e.toString())
                    },
                )
            post(id, name, ask, text.take(MAX_TEXT), working = false)
        }
    }

    private fun channel() = nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.agent_channel), NotificationManager.IMPORTANCE_DEFAULT))

    private fun post(
        id: Int,
        name: String,
        ask: String,
        text: String,
        working: Boolean,
    ) {
        if (!nm.areNotificationsEnabled()) return
        val builder =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$name: ${ask.take(TITLE)}")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(working)
                .setOngoing(working)
        if (working) {
            builder.setProgress(0, 0, true)
            LiveUpdates.promote(builder, name, live())
        } else {
            val input = RemoteInput.Builder(REPLY).setLabel(context.getString(R.string.agent_reply_hint)).build()
            val reply =
                PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, BackgroundAgentReply::class.java).putExtra(EXTRA_ID, id),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.agent_reply), reply).addRemoteInput(input).build())
            builder.setAutoCancel(false)
        }
        runCatching { nm.notify(TAG, id, builder.build()) }
    }

    companion object {
        const val PREFIX = "agent:"
        const val REPLY = "reply"
        const val EXTRA_ID = "id"
        private const val TAG = "agent-answer"
        private const val CHANNEL = "agent-answers"
        private const val BASE_ID = 7_000
        private const val SECONDS = 600
        private const val THINK_SECONDS = 240
        private const val MAX_TEXT = 6_000
        private const val TITLE = 60
    }
}

class BackgroundAgentReply : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(BackgroundAgents.REPLY)?.toString()?.trim()
        val id = intent.getIntExtra(BackgroundAgents.EXTRA_ID, -1)
        if (text.isNullOrEmpty() || id < 0) return
        val runtime = (context.applicationContext as? App)?.runtime ?: return
        runtime.backgroundAgents.run(text, continuing = true, id = id)
    }
}
