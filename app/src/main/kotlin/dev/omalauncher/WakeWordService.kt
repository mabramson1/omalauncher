package dev.omalauncher

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.MainThread
import dev.omalauncher.system.hasPermission
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.WakeWord
import dev.omalauncher.voice.WakeWordModel

class WakeWordService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wake: WakeWord? = null
    private var listeningFor: WakeWordModel.Phrase? = null
    private val runtime get() = (application as App).runtime

    override fun onBind(intent: Intent?): IBinder? = null

    override fun getResources(): Resources = application?.resources ?: super.getResources()

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val phrase = runtime.voice.wakePhrase
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.wake_channel), NotificationManager.IMPORTANCE_MIN))
        val started = runCatching { startForeground(ID, notification(phrase), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
        if (started.isFailure) {
            Log.w(TAG, "can't listen in the background", started.exceptionOrNull())
            stopSelf()
            return START_NOT_STICKY
        }
        if (listeningFor != phrase) {
            wake?.stop()
            listeningFor = phrase
            wake = WakeWord(this, phrase, ::paused) { main.post(::heard) }.also { it.start() }
            Speech.claim = { wake?.release() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wake?.stop()
        wake = null
        Speech.claim = null
        super.onDestroy()
    }

    private fun paused(): Boolean =
        getSystemService(PowerManager::class.java)?.let { !it.isInteractive || it.isPowerSaveMode } != false ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true ||
            getSystemService(AudioManager::class.java)?.mode != AudioManager.MODE_NORMAL ||
            Speech.listeningAnywhere ||
            runtime.speaker.speaking ||
            VoiceActivity.front != null

    @MainThread
    private fun heard() {
        if (!ScreenAgent.heard()) runtime.openVoice()
    }

    private fun notification(phrase: WakeWordModel.Phrase): Notification {
        val off = PendingIntent.getActivity(this, ID, VoiceActivity.back(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification
            .Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.wake_listening, phrase.said))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(off)
            .build()
    }

    companion object {
        private const val TAG = "WakeWordService"
        private const val CHANNEL = "wake"
        private const val ID = 6200

        @Volatile private var declaredHere: Boolean? = null

        fun declared(context: Context): Boolean =
            declaredHere ?: runCatching { context.packageManager.getServiceInfo(ComponentName(context, WakeWordService::class.java), 0) }.isSuccess.also { declaredHere = it }

        @MainThread
        fun sync(context: Context) {
            if (!declared(context)) return
            val voice = (context.applicationContext as App).runtime.voice
            val wanted = voice.orb(Orb.WakeWord) && WakeWordModel.files.downloaded(context) && context.hasPermission(Manifest.permission.RECORD_AUDIO)
            val intent = Intent(context, WakeWordService::class.java)
            if (wanted) {
                runCatching { context.startForegroundService(intent) }.onFailure { Log.w(TAG, "can't start", it) }
            } else {
                context.stopService(intent)
            }
        }
    }
}
