package dev.omalauncher.hidden

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.MainThread
import dev.omalauncher.App

class BackgroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun getResources(): Resources = application?.resources ?: super.getResources()

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val background = (application as? App)?.runtime?.background
        if (background == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            stopSelf()
            return START_NOT_STICKY
        }
        val started = runCatching { startForeground(BackgroundNews.ID, background.notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
        if (started.isFailure) Log.w(TAG, "can't keep working in the background", started.exceptionOrNull())
        up = this
        if (started.isFailure || !background.working) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (up === this) up = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "background"

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, BackgroundService::class.java)) }.onFailure { Log.w(TAG, "can't start", it) }
        }

        private var up: BackgroundService? = null

        @MainThread
        fun stop() {
            up?.stopSelf()
            up = null
        }
    }
}
