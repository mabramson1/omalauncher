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
    private val timer: () -> Boolean = { true },
    private val samsungCard: () -> Boolean = { false },
) {
    private val nm = context.getSystemService(NotificationManager::class.java)

    private val since = java.util.concurrent.ConcurrentHashMap<String, Long>()

    val onSamsung get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    fun show(
        tag: String,
        title: String,
        text: String?,
        chip: String?,
        step: Pair<Int, Int>? = null,
        tap: PendingIntent? = null,
        stop: Pair<String, PendingIntent>? = null,
        extra: List<Notification.Action> = emptyList(),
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
        if (Build.VERSION.SDK_INT >= 36) {
            val style = Notification.ProgressStyle()
            if (step == null) style.setProgressIndeterminate(true) else style.setProgressSegments(listOf(Notification.ProgressStyle.Segment(step.second.coerceAtLeast(1)))).setProgress(step.first)
            builder.setStyle(style)
        } else if (step == null) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(step.second, step.first, false)
        }
        val started = since.getOrPut(tag) { System.currentTimeMillis() }
        if (timer()) builder.setWhen(started).setShowWhen(true).setUsesChronometer(true)
        if (onSamsung && samsungCard() && Build.VERSION.SDK_INT >= 36) builder.addExtras(samsungExtras(title, text, chip))
        tap?.let(builder::setContentIntent)
        for (action in extra) builder.addAction(action)
        stop?.let { (label, intent) -> builder.addAction(Notification.Action.Builder(null, label, intent).build()) }
        promote(builder, chip, true)
        runCatching { nm.notify(tag, ID, builder.build()) }
    }

    enum class Promotion { Promoted, NotAllowed, Unqualified, Missing }

    fun promotion(tag: String): Promotion {
        val posted = runCatching { nm.activeNotifications }.getOrNull()?.firstOrNull { it.tag == tag && it.id == ID }?.notification ?: return Promotion.Missing
        if (Build.VERSION.SDK_INT < 36) return Promotion.Unqualified
        return when {
            posted.flags and Notification.FLAG_PROMOTED_ONGOING != 0 -> Promotion.Promoted
            !nm.canPostPromotedNotifications() -> Promotion.NotAllowed
            else -> Promotion.Unqualified
        }
    }

    private fun samsungExtras(
        title: String,
        text: String?,
        chip: String?,
    ) = Bundle().apply {
        putInt("$ONE_UI.style", 1)
        putString("$ONE_UI.primaryInfo", title)
        text?.let { putString("$ONE_UI.secondaryInfo", it) }
        putString("$ONE_UI.chipExpandedText", chip?.takeIf { it.isNotBlank() } ?: title)
        putString("$ONE_UI.nowbarPrimaryInfo", title)
        text?.let { putString("$ONE_UI.nowbarSecondaryInfo", it) }
        putInt("$ONE_UI.actionType", 1)
        putInt("$ONE_UI.actionPrimarySet", 0)
    }

    fun clear(tag: String) {
        since.remove(tag)
        runCatching { nm.cancel(tag, ID) }
    }

    companion object {
        private const val CHANNEL = "live"
        private const val ONE_UI = "android.ongoingActivityNoti"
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
