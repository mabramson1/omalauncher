package dev.omalauncher.system

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.annotation.MainThread
import androidx.compose.runtime.mutableStateListOf
import dev.omalauncher.R
import dev.omalauncher.voice.MessageTalk
import dev.omalauncher.voice.Speaker
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.VoiceSession
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.runtime.MediaListener
import dev.omalauncher.widgets.runtime.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@MainThread
class ReadAloud(
    private val context: Context,
    private val scope: CoroutineScope,
    private val voice: () -> VoiceSession,
    private val speaker: Speaker,
    private val notifications: () -> Notifications,
    private val elsewhere: () -> Boolean,
) {
    val senders = mutableStateListOf<String>()

    private var watching: Job? = null

    private var newest = 0L

    private val read = LinkedHashSet<String>()

    private val waiting = ArrayDeque<Notifications.Incoming>()

    private var talking: Job? = null

    private val speech by lazy { Speech(context.applicationContext) { speaker.locale } }

    fun sync() {
        val on = voice().readsMessages
        if (on == (watching != null)) return
        watching?.cancel()
        watching = null
        if (!on) {
            talking?.cancel()
            waiting.clear()
            return
        }
        newest = System.currentTimeMillis()
        watching = scope.launch { MediaListener.changes.collect { look() } }
    }

    private suspend fun look() {
        val all = withContext(Dispatchers.Default) { runCatching { notifications().messages() }.getOrDefault(emptyList()) }
        for (m in all) if (m.from !in senders) senders.add(0, m.from)
        while (senders.size > SENDERS) senders.removeAt(senders.lastIndex)
        val fresh = all.filter { it.at > newest - SLACK_MS && read.add(it.key + "|" + it.at + "|" + it.text.hashCode()) }.sortedBy { it.at }
        while (read.size > REMEMBERED) read.remove(read.first())
        if (fresh.isEmpty() || !inTheEars() || !undisturbed()) return
        val from = voice().readsFrom
        waiting += fresh.filter { from.isEmpty() || it.from in from }
        while (waiting.size > MOST_WAITING) waiting.removeFirst()
        if (waiting.isNotEmpty() && talking?.isActive != true) talking = scope.launch { goThrough() }
    }

    private fun inTheEars(): Boolean = context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in EARS } == true

    private fun undisturbed(): Boolean = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter.let { it == null || it == NotificationManager.INTERRUPTION_FILTER_ALL || it == NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    private fun free(): Boolean =
        !speaker.speaking && !Speech.listeningAnywhere && !elsewhere() && !voice().busy && voice().approvals.isEmpty() && context.getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_NORMAL

    private suspend fun goThrough() {
        while (true) {
            val m = waiting.removeFirstOrNull() ?: return
            withTimeoutOrNull(PATIENCE_MS) { while (!free()) delay(STEP_MS) } ?: continue
            if (!inTheEars()) continue
            voice().apart = true
            try {
                talk(m)
            } finally {
                voice().apart = false
            }
        }
    }

    private suspend fun talk(m: Notifications.Incoming) {
        val replies = m.canReply && Speech.listensInBackground(context) && context.hasPermission(Manifest.permission.RECORD_AUDIO)
        val talk = MessageTalk(replies)
        val what = VoiceSession.spokenText(m.text).take(LONGEST)
        val from = if (m.group == null) str(R.string.read_from, m.from, m.app) else str(R.string.read_from_group, m.from, m.group, m.app)
        if (!say(str(if (replies) R.string.read_message_reply else R.string.read_message, from, what)) || !replies) return
        while (true) {
            val goesOn =
                when (val step = talk.heard(listen(talk.dictating) ?: return)) {
                    MessageTalk.Step.Read -> say(what)
                    MessageTalk.Step.AskWhat -> say(str(R.string.read_what_to_say))
                    is MessageTalk.Step.Confirm -> say(str(R.string.read_confirm, step.text, m.group ?: m.from))
                    is MessageTalk.Step.Send -> {
                        say(str(if (sent(m, step.text)) R.string.read_sent else R.string.read_gone))
                        false
                    }
                    MessageTalk.Step.NotSent -> {
                        say(str(R.string.read_not_sent))
                        false
                    }
                    MessageTalk.Step.End -> false
                }
            if (!goesOn) return
        }
    }

    private suspend fun sent(
        m: Notifications.Incoming,
        text: String,
    ): Boolean {
        val there = withContext(Dispatchers.Default) { notifications().messages() }.any { it.key == m.key && it.group == m.group && (m.group != null || it.from == m.from) }
        if (there) notifications().control("reply", m.key, Str(text))
        return there
    }

    private suspend fun say(text: String): Boolean {
        speaker.speak(text)
        while (speaker.speaking) {
            if (!inTheEars()) {
                speaker.stop()
                return false
            }
            delay(STEP_MS)
        }
        return true
    }

    private suspend fun listen(longer: Boolean): String? {
        var heard: String? = null
        try {
            speech.start(hold = true, quietStop = if (longer) DICTATED_MS else QUIET_MS, waitStop = WAIT_MS) { heard = it }
            withTimeoutOrNull(LONGEST_ANSWER_MS) { while (speech.listening) delay(STEP_MS) }
        } finally {
            speech.cancel()
        }
        return heard
    }

    private fun str(
        id: Int,
        vararg args: Any,
    ) = context.getString(id, *args)

    private companion object {
        const val SENDERS = 12
        const val REMEMBERED = 200
        const val MOST_WAITING = 4
        const val SLACK_MS = 2_000L
        const val PATIENCE_MS = 2 * 60_000L
        const val STEP_MS = 100L
        const val LONGEST = 500
        const val QUIET_MS = 1_300L
        const val DICTATED_MS = 2_000L
        const val WAIT_MS = 6_000L
        const val LONGEST_ANSWER_MS = 45_000L
        val EARS =
            setOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_HEARING_AID,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
            )
    }
}
