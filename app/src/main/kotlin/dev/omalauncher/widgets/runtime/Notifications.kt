package dev.omalauncher.widgets.runtime

import android.app.ActivityOptions
import android.app.Notification
import android.app.Person
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import androidx.core.graphics.drawable.toBitmap
import android.os.Bundle
import android.os.Build
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import dev.omalauncher.apps.AppLabels
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.lang.num
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import dev.omalauncher.widgets.lang.textOrNull

class Notifications(
    private val context: Context,
    private val media: Media,
    private val profile: (UserHandle) -> String?,
) {
    private val worker = Dispatchers.Default.limitedParallelism(1)

    private val labels = AppLabels(context)

    private val pictures = NotificationPictures<Bitmap>()

    fun art(src: String): Bitmap? = pictures[src]

    private fun shown(): List<StatusBarNotification> {
        val listener = MediaListener.connected ?: return emptyList()
        val all = runCatching { listener.activeNotifications }.getOrNull().orEmpty()
        val hidden = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY
        return all.filter { it.notification.flags and hidden == 0 && (title(it) != null || text(it) != null) }.sortedByDescending { it.postTime }
    }

    private fun title(sbn: StatusBarNotification) = extra(sbn, Notification.EXTRA_TITLE)

    private fun text(sbn: StatusBarNotification) = extra(sbn, Notification.EXTRA_TEXT)

    // Another app's extras can fail to unparcel; such a notification has no title or text, so it isn't listed.
    private fun extra(
        sbn: StatusBarNotification,
        name: String,
    ) = runCatching { sbn.notification.extras.getCharSequence(name) }.getOrNull()?.toString()?.takeIf { it.isNotBlank() }

    @Suppress("DEPRECATION")
    private fun sender(sbn: StatusBarNotification) =
        runCatching { sbn.notification.extras.getParcelable<ApplicationInfo>(EXTRA_APP_INFO) }.getOrNull()

    fun value(): Value {
        val available = media.granted && MediaListener.connected != null
        val shown = if (available) shown() else emptyList()
        val newest = shown.take(MAX_ITEMS)
        val sources = pictures.sources(newest.flatMap(::picturesOf))
        val items =
            newest.map { sbn ->
                val kind = profile(sbn.user)
                Obj(
                    mapOf(
                        "key" to Str(sbn.key),
                        "app" to Str(labels.get(sbn.packageName, sender(sbn))),
                        "package" to Str(sbn.packageName),
                        "profile" to (kind?.let(::Str) ?: Null),
                        "icon" to Str("app:" + sbn.packageName + (kind?.let { "@$it" } ?: "")),
                        "title" to Str(title(sbn).orEmpty()),
                        "text" to Str(text(sbn).orEmpty()),
                        "picture" to (sources[PICTURE + sbn.key]?.let(::Str) ?: Null),
                        "largeIcon" to (sources[LARGE_ICON + sbn.key]?.let(::Str) ?: Null),
                        "messages" to Lst(said(sbn).takeLast(MAX_MESSAGES).map(::message)),
                        "time" to Num(Math.floor(sbn.postTime / 1000.0)),
                        "clearable" to bool(sbn.isClearable),
                        "actions" to Lst(actions(sbn).map(::action)),
                    ),
                )
            }
        return Obj(mapOf("available" to bool(available), "count" to Num(shown.size.toDouble()), "items" to Lst(items)))
    }

    data class Incoming(
        val key: String,
        val app: String,
        val from: String,
        val group: String?,
        val text: String,
        val at: Long,
        val canReply: Boolean,
    )

    fun messages(): List<Incoming> =
        shown().mapNotNull { sbn ->
            if (sbn.packageName == context.packageName) return@mapNotNull null
            val said = said(sbn)
            if (said.isEmpty() && sbn.notification.category != Notification.CATEGORY_MESSAGE) return@mapNotNull null
            val last = said.lastOrNull()
            val sender = last?.senderPerson
            if (last != null && (sender == null || sender.isSame(me(sbn)))) return@mapNotNull null
            val from = sender?.name?.toString()?.takeIf { it.isNotBlank() } ?: title(sbn) ?: return@mapNotNull null
            val text = last?.text?.toString()?.takeIf { it.isNotBlank() } ?: text(sbn) ?: return@mapNotNull null
            Incoming(sbn.key, labels[sbn.packageName], from, group(sbn), text, last?.timestamp?.takeIf { it > 0 } ?: sbn.postTime, actions(sbn).any(::replies))
        }

    private fun said(sbn: StatusBarNotification): List<Notification.MessagingStyle.Message> =
        if (Build.VERSION.SDK_INT < 30) emptyList() else runCatching { Notification.MessagingStyle.Message.getMessagesFromBundleArray(sbn.notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES)) }.getOrNull().orEmpty()

    private fun message(m: Notification.MessagingStyle.Message) =
        Obj(mapOf("sender" to Str(m.senderPerson?.name?.toString().orEmpty()), "text" to Str(m.text?.toString().orEmpty()), "time" to Num(Math.floor(m.timestamp / 1000.0))))

    private fun me(sbn: StatusBarNotification): Person? = runCatching { sbn.notification.extras.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON) }.getOrNull()

    private fun Person.isSame(other: Person?) = other != null && name?.toString() == other.name?.toString() && key == other.key

    private fun group(sbn: StatusBarNotification): String? =
        (extra(sbn, Notification.EXTRA_CONVERSATION_TITLE) ?: title(sbn))?.takeIf { runCatching { sbn.notification.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) }.getOrDefault(false) }

    private fun picturesOf(sbn: StatusBarNotification) =
        listOf(
            NotificationPictures.Shown(PICTURE + sbn.key, sbn.postTime) { picture(sbn) },
            NotificationPictures.Shown(LARGE_ICON + sbn.key, sbn.postTime) { sbn.notification.getLargeIcon()?.let(::bitmap) },
        )

    private fun picture(sbn: StatusBarNotification): Bitmap? =
        runCatching { sbn.notification.extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE) }.getOrNull()
            ?: runCatching { sbn.notification.extras.getParcelable<Icon>(Notification.EXTRA_PICTURE_ICON) }.getOrNull()?.let(::bitmap)

    private fun bitmap(icon: Icon): Bitmap? =
        runCatching {
            icon.loadDrawable(context)?.let { d ->
                val scale = (MAX_PICTURE_SIDE.toFloat() / maxOf(d.intrinsicWidth, d.intrinsicHeight, 1)).coerceAtMost(1f)
                d.toBitmap((d.intrinsicWidth * scale).toInt().coerceAtLeast(1), (d.intrinsicHeight * scale).toInt().coerceAtLeast(1))
            }
        }.getOrNull()

    private fun actions(sbn: StatusBarNotification): List<Notification.Action> = sbn.notification.actions.orEmpty().toList()

    private fun replies(a: Notification.Action) = a.remoteInputs.orEmpty().any { it.allowFreeFormInput }

    private fun action(a: Notification.Action) = Obj(mapOf("title" to Str(a.title?.toString().orEmpty()), "reply" to bool(replies(a))))

    fun updates(): Flow<Value> = MediaListener.changes.map { withContext(worker) { value() } }.distinctUntilChanged()

    fun control(
        command: String,
        key: String?,
        arg: Value?,
    ) {
        val listener = MediaListener.connected
        if (!media.granted || listener == null) return media.openAccessSettings()
        if (command == "clear") return listener.cancelAllNotifications()
        if (command == "snoozeAll") {
            val ms = snoozeMs(key?.toDoubleOrNull()) ?: return
            for (sbn in shown()) if (sbn.isClearable) runCatching { listener.snoozeNotification(sbn.key, ms) }
            return
        }
        // Android has no unsnooze for apps, but snoozing a snoozed one again replaces its time: a moment, and it's back.
        if (command == "unsnooze" || command == "unsnoozeAll") {
            val snoozed = runCatching { listener.snoozedNotifications }.getOrNull().orEmpty()
            for (sbn in snoozed) if (command == "unsnoozeAll" || sbn.key == key) runCatching { listener.snoozeNotification(sbn.key, UNSNOOZE_MS) }
            return
        }
        val sbn = key?.let { runCatching { listener.getActiveNotifications(arrayOf(it)) }.getOrNull()?.firstOrNull() } ?: return
        when (command) {
            "open" -> if (send(sbn.notification.contentIntent)) autoCancel(listener, sbn)
            "dismiss" -> listener.cancelNotification(sbn.key)
            "snooze" -> snoozeMs(arg?.num())?.let { if (sbn.isClearable) runCatching { listener.snoozeNotification(sbn.key, it) } }
            "action" -> {
                val action = arg?.num()?.toInt()?.let { actions(sbn).getOrNull(it) } ?: return
                // A reply button pressed bare sends the app no text.
                if (!replies(action)) send(action.actionIntent)
            }
            "reply" -> {
                val text = arg.textOrNull()?.takeIf { it.isNotBlank() } ?: return
                val action = actions(sbn).firstOrNull(::replies) ?: return
                val inputs = action.remoteInputs.filter { it.allowFreeFormInput }.toTypedArray()
                val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                RemoteInput.addResultsToIntent(inputs, fill, Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } })
                // Typed, as from the keyboard: some apps treat a reply picked from suggestions differently.
                RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
                send(action.actionIntent, fill)
            }
        }
    }

    /** Android's shortest snooze that still reliably ends. */
    private val UNSNOOZE_MS = 1000L

    private fun snoozeMs(seconds: Double?) = seconds?.takeIf { it > 0 }?.coerceIn(60.0, 7 * 24 * 3600.0)?.let { (it * 1000).toLong() }

    private fun send(
        intent: PendingIntent?,
        fill: Intent? = null,
    ): Boolean {
        intent ?: return false
        // Since Android 14 the sender has to say that it may start the app.
        val options =
            if (Build.VERSION.SDK_INT >= 34) {
                @Suppress("DEPRECATION")
                ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
            } else {
                null
            }
        return runCatching { intent.send(context, 0, fill, null, null, null, options) }.isSuccess
    }

    private fun autoCancel(
        listener: MediaListener,
        sbn: StatusBarNotification,
    ) {
        if (sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) listener.cancelNotification(sbn.key)
    }

    companion object {
        private const val MAX_ITEMS = 50
        private const val MAX_MESSAGES = 25
        private const val MAX_PICTURE_SIDE = 1080
        private const val PICTURE = "picture "
        private const val LARGE_ICON = "large "
        private const val EXTRA_APP_INFO = "android.appInfo"
    }
}
