package dev.omalauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.os.IBinder
import android.util.Log
import android.content.ComponentName
import androidx.annotation.MainThread

class SkydiveService : Service() {
    private val runtime get() = (application as App).runtime

    override fun onBind(intent: Intent?): IBinder? = null

    override fun getResources(): Resources = application?.resources ?: super.getResources()

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == STOP) {
            runtime.skydive.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.skydive_channel), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, SkydiveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification =
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.skydive_title))
                .setContentText(getString(R.string.skydive_running))
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, getString(R.string.skydive_stop), stop).build())
                .build()
        val started = runCatching { startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
        if (started.isFailure) Log.w(TAG, "can't keep listening in other apps", started.exceptionOrNull())
        up = this
        if (started.isFailure || runtime.skydive.state == Skydive.State.Off) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (up === this) up = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "skydive"
        private const val CHANNEL = "skydive"
        private const val ID = 7341
        private const val STOP = "dev.omalauncher.SKYDIVE_STOP"

        fun start(context: Context) {
            if (runCatching { context.packageManager.getServiceInfo(ComponentName(context, SkydiveService::class.java), 0) }.isFailure) return
            runCatching { context.startForegroundService(Intent(context, SkydiveService::class.java)) }.onFailure { Log.w(TAG, "can't start", it) }
        }

        private var up: SkydiveService? = null

        @MainThread
        fun stop() {
            up?.stopSelf()
            up = null
        }
    }
}
