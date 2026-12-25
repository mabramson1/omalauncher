package dev.omalauncher.voice

import android.app.Activity
import android.content.Intent
import androidx.annotation.MainThread
import dev.omalauncher.linux.Agent
import dev.omalauncher.linux.AgentStore
import dev.omalauncher.linux.Bootstrap
import dev.omalauncher.Skydive
import dev.omalauncher.linux.LinuxApp
import dev.omalauncher.linux.ScreenTasks
import dev.omalauncher.system.Headphones
import dev.omalauncher.system.ScreenApps

interface HasVoiceHost {
    val voiceHost: VoiceHost

    val homeScreen: Class<out Activity>
}

interface VoiceHost {
    val voice: VoiceSession
    val speaker: Speaker
    val agents: AgentStore
    val bootstrap: Bootstrap
    val screenApps: ScreenApps
    val openableLinuxApps: List<LinuxApp>

    val openSettings: (() -> Unit)? get() = null

    val updateWaiting: Boolean get() = false

    @get:MainThread
    val voiceInFront: Boolean

    @MainThread
    fun voiceAside(): Boolean

    val voiceReady: Boolean get() = true

    @MainThread
    fun startForAssist(): Boolean

    fun openVoice()

    fun backToVoice()

    fun pickAgents()

    fun logIn(agent: Agent)

    fun launch(app: LinuxApp)

    val extras: VoiceExtras? get() = null
}

interface VoiceExtras {
    val skydive: Skydive
    val screenTasks: ScreenTasks
    val messages: MessagesAloud
    val headphones: Headphones
    val screenUsedAt: Long
    val atWork: Boolean
    val alarmRings: Boolean

    @MainThread
    fun startSkydive(first: String? = null): Boolean

    @MainThread
    fun woken(lead: Lead)

    fun lookForVoice()

    fun stopEverything()

    suspend fun does(
        q: Quick,
        locked: Boolean,
    ): Quick.Done?

    fun voiceIntent(): Intent
}

interface MessagesAloud {
    val senders: List<String>
    val tried: String?

    fun sync()

    fun tryIt()
}
