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
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.system.hasPermission
import dev.omalauncher.voice.HasVoiceHost
import dev.omalauncher.voice.Lead
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.SpeakerModel
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.VoiceSession
import dev.omalauncher.voice.WakeVoices
import dev.omalauncher.voice.WakeWord
import dev.omalauncher.voice.WakeWordModel

class WakeWordService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val whileLocked by lazy { LockedVoice(this, host, extras) }
    private var wake: WakeWord? = null
    private var listeningFor: List<Any>? = null
    private val host get() = (application as HasVoiceHost).voiceHost
    private val extras get() = checkNotNull(host.extras) { "WakeWordService needs a host with extras" }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun getResources(): Resources = application?.resources ?: super.getResources()

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val phrase = host.voice.wakePhrase.takeIf { wakes(this, host.voice) }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.wake_channel), NotificationManager.IMPORTANCE_MIN))
        val started = runCatching { startForeground(ID, notification(phrase), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
        if (started.isFailure) {
            Log.w(TAG, "can't listen in the background", started.exceptionOrNull())
            stopSelf()
            return START_NOT_STICKY
        }
        if (phrase == null) {
            letGo()
            return START_NOT_STICKY
        }
        val onlyMe = host.voice.onlyMe && SpeakerModel.files.downloaded(this)
        val wanted = listOf(phrase, WakeVoices.changes, onlyMe)
        if (listeningFor != wanted) {
            wake?.stop()
            listeningFor = wanted
            wake = WakeWord(this, phrase, WakeVoices.load(this, phrase.word), WakeVoices.load(this, phrase.stop), onlyMe, events).also { it.start() }
            Speech.claim = { wake?.release() }
        }
        return START_NOT_STICKY
    }

    private fun letGo() {
        wake?.stop()
        wake = null
        listeningFor = null
        Speech.claim = null
        status = null
    }

    override fun onDestroy() {
        letGo()
        super.onDestroy()
    }

    private val events =
        object : WakeWord.Events {
            private var resting: Int? = null

            override fun paused(): Boolean = why().also { resting = it } != null

            override fun working() = extras.atWork

            override fun state(state: WakeWord.State) {
                val now =
                    when (state) {
                        WakeWord.State.Listening -> R.string.voice_wake_listening
                        WakeWord.State.Resting -> resting ?: R.string.voice_wake_listening
                        WakeWord.State.NoMicrophone -> R.string.voice_wake_no_microphone
                        WakeWord.State.Muted -> R.string.voice_wake_muted
                        WakeWord.State.Broken -> R.string.voice_wake_broken
                    }
                if (status != now) status = now
            }

            override fun woken(lead: Lead) {
                main.post {
                    host.voice.log.note("heard the wake word")
                    if (trying) heardATry(lead) else if (locked) whileLocked.woken(lead) else extras.woken(lead)
                }
            }

            override fun almost() {
                main.post { host.voice.log.note("almost the wake word") }
            }

            override fun stopped() {
                main.post {
                    ScreenAgent.tick()
                    extras.stopEverything()
                }
            }
        }

    private val locked get() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun resting(): Boolean {
        if (extras.alarmRings) return false
        val lit = getSystemService(PowerManager::class.java)?.isInteractive == true
        if (lit && !locked) return false
        return !host.voice.whileLocked || !(lit || getSystemService(BatteryManager::class.java)?.isCharging == true)
    }

    private fun why(): Int? =
        when {
            resting() -> R.string.voice_wake_locked
            getSystemService(PowerManager::class.java)?.isPowerSaveMode == true -> R.string.voice_wake_saver
            getSystemService(AudioManager::class.java)?.mode != AudioManager.MODE_NORMAL -> R.string.voice_wake_call
            Speech.listeningAnywhere || learning || host.voice.apart -> R.string.voice_wake_talking
            host.speaker.speaking && host.voice.let { it.orb(Orb.BargeIn) && !it.typing && (it.talkHere || host.voiceInFront) } -> R.string.voice_wake_speaking
            else -> null
        }

    @MainThread
    private fun heardATry(lead: Lead) {
        lead.drop()
        tries++
    }

    private fun notification(phrase: WakeWordModel.Phrase?): Notification {
        val off = PendingIntent.getActivity(this, ID, extras.voiceIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification
            .Builder(this, CHANNEL)
            .setContentTitle(if (phrase == null) getString(R.string.read_standing_by) else getString(R.string.wake_listening, phrase.said))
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

        var status by mutableStateOf<Int?>(null)
            private set

        var tries by mutableIntStateOf(0)
            private set

        @Volatile var trying = false

        @Volatile var learning = false

        fun declared(context: Context): Boolean =
            declaredHere ?: runCatching { context.packageManager.getServiceInfo(ComponentName(context, WakeWordService::class.java), 0) }.isSuccess.also { declaredHere = it }

        private fun wakes(
            context: Context,
            voice: VoiceSession,
        ) = voice.orb(Orb.WakeWord) && WakeWordModel.files.downloaded(context)

        @MainThread
        fun sync(context: Context) {
            if (!declared(context)) return
            val voice = (context.applicationContext as HasVoiceHost).voiceHost.voice
            val wanted = context.hasPermission(Manifest.permission.RECORD_AUDIO) && (voice.readsMessages || wakes(context, voice))
            val intent = Intent(context, WakeWordService::class.java)
            if (wanted) {
                runCatching { context.startForegroundService(intent) }.onFailure { Log.w(TAG, "can't start", it) }
            } else {
                context.stopService(intent)
            }
        }
    }
}
