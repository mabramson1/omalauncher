package dev.omalauncher.hidden

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import dev.omalauncher.BackgroundActivity
import dev.omalauncher.R
import dev.omalauncher.hidden.Background.Asks
import dev.omalauncher.hidden.Background.Phase
import dev.omalauncher.system.LiveUpdates

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class BackgroundNews(
    private val context: Context,
    private val background: Background,
) {
    private val nm = context.getSystemService(NotificationManager::class.java)

    private fun channel(
        id: String,
        name: Int,
        importance: Int,
    ) = id.also { nm.createNotificationChannel(NotificationChannel(id, context.getString(name), importance)) }

    private fun builder(channel: String) =
        Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_notification).setContentIntent(page())

    private fun page() = PendingIntent.getActivity(context, ID, Intent(context, BackgroundActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun button(
        label: Int,
        does: String,
        locked: Boolean = false,
        to: String? = null,
    ): Notification.Action {
        val intent = PendingIntent.getBroadcast(context, does.hashCode(), Intent(context, BackgroundAnswer::class.java).setAction(does).setIdentifier(to), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null, context.getString(label), intent).setAuthenticationRequired(locked).build()
    }

    fun state(): String =
        when (background.phase) {
            Phase.Setup -> context.getString(R.string.background_state_setup)
            Phase.Starting -> context.getString(R.string.background_state_starting)
            Phase.Held -> context.getString(R.string.background_state_held, background.heldFor)
            Phase.Asking -> background.question?.text ?: context.getString(R.string.background_state_asking)
            Phase.Working -> background.steps.lastOrNull() ?: context.getString(R.string.background_state_working)
            Phase.Done, Phase.Stuck -> background.said
            Phase.Off -> ""
        }

    fun going(): Notification {
        val more = background.more
        val text = state() + if (more > 0) " · " + context.resources.getQuantityString(R.plurals.background_more, more, more) else ""
        val b =
            builder(channel(CHANNEL, R.string.background_channel, NotificationManager.IMPORTANCE_LOW))
                .setContentTitle(background.goal.ifEmpty { context.getString(R.string.background_title) })
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
        if (background.hasScreen) b.addAction(button(R.string.background_take_over, BackgroundAnswer.TAKE, locked = true))
        b.addAction(button(R.string.skydive_stop, BackgroundAnswer.STOP))
        LiveUpdates.promote(b, context.getString(R.string.background_chip), true)
        return b.build()
    }

    fun running() {
        if (background.working) runCatching { nm.notify(ID, going()) }
    }

    fun asks(q: Background.Question) {
        val b =
            builder(channel(ASKS, R.string.background_asks_channel, NotificationManager.IMPORTANCE_HIGH))
                .setContentTitle(q.text)
                .setContentText(background.goal)
                .setStyle(Notification.BigTextStyle().bigText(background.goal))
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_REMINDER)
        when (q.asks) {
            Asks.YesNo -> {
                b.addAction(button(R.string.background_yes, BackgroundAnswer.YES, locked = true, to = q.id))
                b.addAction(button(R.string.background_no, BackgroundAnswer.NO, to = q.id))
            }
            Asks.App -> {
                b.addAction(button(R.string.background_yes, BackgroundAnswer.YES, locked = true, to = q.id))
                b.addAction(button(R.string.background_always, BackgroundAnswer.ALWAYS, locked = true, to = q.id))
                b.addAction(button(R.string.background_no, BackgroundAnswer.NO, to = q.id))
            }
            Asks.Words -> {
                val back = PendingIntent.getBroadcast(context, ID, Intent(context, BackgroundAnswer::class.java).setAction(BackgroundAnswer.WORDS).setIdentifier(q.id), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val input = RemoteInput.Builder(BackgroundAnswer.WORDS).setLabel(context.getString(R.string.background_answer_hint)).build()
                b.addAction(Notification.Action.Builder(null, context.getString(R.string.background_answer), back).addRemoteInput(input).build())
            }
        }
        runCatching { nm.notify(ID + 1, b.build()) }
    }

    fun answered() = nm.cancel(ID + 1)

    fun finished() {
        nm.cancel(ID)
        val stuck = background.phase == Phase.Stuck
        val b =
            builder(if (background.watched) channel(ALERTS, R.string.background_alerts_channel, NotificationManager.IMPORTANCE_HIGH) else channel(RESULTS, R.string.background_results_channel, NotificationManager.IMPORTANCE_DEFAULT))
                .setContentTitle(if (stuck) context.getString(R.string.background_stuck, background.goal) else background.goal)
                .setContentText(background.said)
                .setStyle(Notification.BigTextStyle().bigText(background.said))
                .setAutoCancel(true)
        if (background.hasScreen) b.addAction(button(R.string.background_bring, BackgroundAnswer.TAKE, locked = true))
        runCatching { nm.notify(ID + 2, b.build()) }
    }

    fun away() {
        for (id in ID..ID + 2) nm.cancel(id)
    }

    fun clearUnfinished() {
        for (id in ID..ID + 1) nm.cancel(id)
    }

    companion object {
        const val ID = 6310
        private const val CHANNEL = "background"
        private const val ASKS = "background-asks"
        private const val RESULTS = "background-results"
        private const val ALERTS = "background-alerts"
    }
}
