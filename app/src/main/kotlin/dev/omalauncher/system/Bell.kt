package dev.omalauncher.system

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import dev.omalauncher.App
import dev.omalauncher.R
import org.json.JSONArray
import org.json.JSONObject

class Bell(
    private val context: Context,
) {
    data class Ring(
        val id: Int,
        val at: Long,
        val label: String,
        val counts: Boolean,
    )

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("bell", Context.MODE_PRIVATE)

    @Volatile private var rang: Pair<Int, Long>? = null

    val ringing: Int? get() = rang?.takeIf { SystemClock.elapsedRealtime() - it.second < RINGS_MS }?.first

    fun set(
        at: Long,
        label: String,
        counts: Boolean,
    ): Boolean {
        if (!notifications.areNotificationsEnabled()) return false
        val all = saved()
        val ring = Ring((all.maxOfOrNull { it.id } ?: 0) % MOST + 1, at, label, counts)
        if (!schedule(ring)) return false
        save(all.filter { it.id != ring.id } + ring)
        showWaiting(ring)
        return true
    }

    private fun schedule(ring: Ring): Boolean {
        if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) return false
        val open = PendingIntent.getActivity(context, BASE + ring.id, context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return runCatching { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(ring.at, open), pending(RING, ring.id)) }.onFailure { Log.w(TAG, "can't set it", it) }.isSuccess
    }

    fun ring(id: Int) {
        val ring = saved().firstOrNull { it.id == id } ?: return
        save(saved() - ring)
        val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val channel =
            NotificationChannel(RINGING, context.getString(R.string.bell_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(tone(), sound)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        notifications.createNotificationChannel(channel)
        val stop = pending(STOP, id)
        val shown =
            Notification
                .Builder(context, RINGING)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ring.label)
                .setContentText(context.getString(R.string.bell_ringing))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentIntent(stop)
                .setDeleteIntent(stop)
                .setTimeoutAfter(RINGS_MS)
                .addAction(Notification.Action.Builder(null, context.getString(R.string.live_stop), stop).build())
                .build()
        shown.flags = shown.flags or Notification.FLAG_INSISTENT
        rang = id to SystemClock.elapsedRealtime()
        notifications.cancel(BASE + id)
        notifications.notify(BASE + id, shown)
    }

    private fun tone() =
        listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE)
            .firstOrNull { runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, it) }.getOrNull() != null }
            .let { RingtoneManager.getDefaultUri(it ?: RingtoneManager.TYPE_NOTIFICATION) }

    fun hush() {
        ringing?.let(::stop)
    }

    fun stop(id: Int) {
        if (rang?.first == id) rang = null
        alarms.cancel(pending(RING, id))
        save(saved().filter { it.id != id })
        notifications.cancel(BASE + id)
    }

    fun restore() {
        val now = System.currentTimeMillis()
        val (missed, coming) = saved().partition { it.at <= now }
        for (r in coming) if (schedule(r)) showWaiting(r)
        for (r in missed) ring(r.id)
    }

    private fun showWaiting(ring: Ring) {
        notifications.createNotificationChannel(NotificationChannel(WAITING, context.getString(R.string.bell_waiting_channel), NotificationManager.IMPORTANCE_LOW))
        val stop = pending(STOP, ring.id)
        val b =
            Notification
                .Builder(context, WAITING)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ring.label)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, context.getString(R.string.bell_cancel), stop).build())
        if (ring.counts) b.setShowWhen(true).setWhen(ring.at).setUsesChronometer(true).setChronometerCountDown(true)
        notifications.notify(BASE + ring.id, b.build())
    }

    private fun pending(
        action: String,
        id: Int,
    ) = PendingIntent.getBroadcast(context, BASE + id, Intent(context, BellReceiver::class.java).setAction(action).putExtra(ID, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun saved(): List<Ring> = read(prefs.getString(RINGS, null))

    private fun save(rings: List<Ring>) = prefs.edit(commit = true) { putString(RINGS, write(rings)) }

    companion object {
        private const val TAG = "Bell"
        private const val RINGS = "rings"
        private const val WAITING = "bell-waiting"
        private const val RINGING = "bell"
        private const val BASE = 8_100
        private const val MOST = 50
        private const val RINGS_MS = 10 * 60_000L
        const val RING = "ring"
        const val STOP = "stop"
        const val ID = "id"

        internal fun write(rings: List<Ring>): String = JSONArray(rings.map { JSONObject().put("id", it.id).put("at", it.at).put("label", it.label).put("counts", it.counts) }).toString()

        internal fun read(text: String?): List<Ring> =
            runCatching {
                val all = JSONArray(text.orEmpty())
                (0 until all.length()).mapNotNull(all::optJSONObject).map { Ring(it.getInt("id"), it.getLong("at"), it.optString("label"), it.optBoolean("counts")) }
            }.getOrDefault(emptyList())
    }
}

class BellReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val bell = (context.applicationContext as? App)?.runtime?.bell ?: return
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> bell.restore()
            Bell.RING -> bell.ring(intent.getIntExtra(Bell.ID, -1))
            Bell.STOP -> bell.stop(intent.getIntExtra(Bell.ID, -1))
        }
    }
}
