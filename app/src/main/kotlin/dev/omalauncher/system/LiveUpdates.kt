package dev.omalauncher.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import dev.omalauncher.R

class LiveUpdates(
    private val context: Context,
    private val enabled: () -> Boolean,
) {
    private val nm = context.getSystemService(NotificationManager::class.java)

    fun show(
        tag: String,
        title: String,
        text: String?,
        chip: String?,
        step: Pair<Int, Int>? = null,
        tap: PendingIntent? = null,
        stop: Pair<String, PendingIntent>? = null,
    ) {
        if (!enabled() || !nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.live_channel), NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) },
        )
        val builder =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
        if (step == null) builder.setProgress(0, 0, true) else builder.setProgress(step.second, step.first, false)
        tap?.let(builder::setContentIntent)
        stop?.let { (label, intent) -> builder.addAction(Notification.Action.Builder(null, label, intent).build()) }
        promote(builder, chip, true)
        runCatching { nm.notify(tag, ID, builder.build()) }
    }

    fun clear(tag: String) {
        runCatching { nm.cancel(tag, ID) }
    }

    companion object {
        private const val CHANNEL = "live"
        private const val ID = 6100

        fun promote(
            builder: Notification.Builder,
            chip: String?,
            on: Boolean,
        ): Notification.Builder {
            if (!on || Build.VERSION.SDK_INT < 36) return builder
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                builder.setRequestPromotedOngoing(true)
            } else {
                builder.addExtras(Bundle().apply { putBoolean(PROMOTED_EXTRA, true) })
            }
            chip?.takeIf { it.isNotBlank() }?.let { builder.setShortCriticalText(it.take(CHIP)) }
            return builder
        }

        private const val CHIP = 12
        private const val PROMOTED_EXTRA = "android.requestPromotedOngoing"
    }
}
