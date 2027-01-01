package dev.omalauncher.ui.voice

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.App
import dev.omalauncher.BuildConfig
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import dev.omalauncher.Skydive
import dev.omalauncher.WakeWordService
import dev.omalauncher.system.hasPermission
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.voice.MicProbe
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.OwnSpeech
import dev.omalauncher.voice.ParakeetModel
import dev.omalauncher.voice.Speaker
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.SupertonicModel
import dev.omalauncher.voice.VoiceSession
import dev.omalauncher.voice.WakeVoices
import dev.omalauncher.voice.WakeWordModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Health { Good, Bad, Could }

private class Finding(
    val name: String,
    val health: Health,
    val said: String,
    val fix: String? = null,
    val act: () -> Unit = {},
)

@Composable
internal fun CheckUp(
    session: VoiceSession,
    speaker: Speaker,
    skydive: Skydive?,
) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    if (!open) {
        BracketAction(stringResource(R.string.check_up), Palette.accent, Modifier.offset(x = (-8).dp)) { open = true }
        return
    }
    var returns by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        returns++
        onPauseOrDispose {}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { returns++ }
    val allowed = remember(returns) { context.hasPermission(Manifest.permission.RECORD_AUDIO) }
    var mic by remember { mutableStateOf<MicProbe.Result?>(null) }
    LaunchedEffect(returns, allowed) {
        mic = null
        if (!allowed) return@LaunchedEffect
        Speech.quiet()
        WakeWordService.learning = true
        try {
            Speech.claim?.invoke()
            mic = withContext(Dispatchers.IO) { MicProbe.listen() }
        } finally {
            WakeWordService.learning = false
        }
    }
    LaunchedEffect(returns) { if (skydive?.hasKey == true && !skydive.checking) skydive.checkKey() }
    val findings =
        buildList {
            add(microphone(context, allowed, mic) { permission.launch(Manifest.permission.RECORD_AUDIO) })
            add(recognition(speaker))
            add(reading(session, speaker))
            volume(context, returns)?.let(::add)
            add(agent(session))
            if (ScreenAgent.declared(context)) add(screen(context))
            if (WakeWordService.declared(context)) add(wakeWord(session))
            if (skydive != null) add(gemini(context, skydive))
            add(notifications(context, returns))
        }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(stringResource(R.string.check_up_title), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))
        for (f in findings) FindingRow(f)
        TalkTest(speaker)
        BasicText(stringResource(R.string.oma_log_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row(Modifier.offset(x = (-8).dp)) {
            if (!session.log.empty) BracketAction(stringResource(R.string.oma_log_share), Palette.accent) { shareText(context, "oma-log.txt", session.log.text(about(findings))) }
            BracketAction(stringResource(R.string.check_up_again), Palette.accent) { returns++ }
            BracketAction(stringResource(R.string.check_up_close), Palette.muted) { open = false }
        }
    }
}

private fun about(findings: List<Finding>) =
    "launcher ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n" + findings.joinToString("\n") { "${it.name}: ${it.health.name.lowercase()}, ${it.said}" }

@Composable
private fun FindingRow(f: Finding) {
    val color =
        when (f.health) {
            Health.Good -> Palette.green
            Health.Bad -> Palette.red
            Health.Could -> Palette.named("yellow") ?: Palette.accent
        }
    val mark =
        when (f.health) {
            Health.Good -> "✓"
            Health.Bad -> "✗"
            Health.Could -> "·"
        }
    Column {
        BasicText("$mark ${f.name}", style = Mono.copy(color = color, fontSize = TextSize.Item))
        BasicText(f.said, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        if (f.fix != null) BracketAction(f.fix, Palette.accent, Modifier.offset(x = (-8).dp), f.act)
    }
}

@Composable
private fun TalkTest(speaker: Speaker) {
    val context = LocalContext.current
    val speech = remember { Speech(context.applicationContext) { speaker.locale } }
    DisposableEffect(speech) { onDispose { speech.cancel() } }
    var heard by remember { mutableStateOf<String?>(null) }
    val back = heard?.let { if (it.isBlank()) stringResource(R.string.check_talk_nothing) else stringResource(R.string.check_talk_heard, it) }
    LaunchedEffect(back) { if (back != null) speaker.speak(back) }
    Column {
        BasicText(stringResource(R.string.check_talk), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))
        BasicText(if (speech.listening) speech.text.ifBlank { stringResource(R.string.voice_orb_listening) } else speech.error ?: back ?: stringResource(R.string.check_talk_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BracketAction(stringResource(if (speech.listening) R.string.voice_parakeet_cancel else R.string.check_talk_try), Palette.accent, Modifier.offset(x = (-8).dp)) {
            if (speech.listening) {
                speech.cancel()
            } else {
                heard = null
                speaker.stop()
                speech.start(hold = true, quietStop = TALK_QUIET_MS, waitStop = TALK_WAIT_MS) { heard = it }
            }
        }
    }
}

@Composable
private fun microphone(
    context: Context,
    allowed: Boolean,
    result: MicProbe.Result?,
    ask: () -> Unit,
): Finding {
    val name = stringResource(R.string.check_mic)
    val settings = { open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
    return when {
        !allowed -> Finding(name, Health.Bad, stringResource(R.string.check_mic_denied), stringResource(R.string.check_allow), ask)
        result == null -> Finding(name, Health.Could, stringResource(R.string.check_mic_checking))
        result == MicProbe.Result.Fine -> Finding(name, Health.Good, stringResource(R.string.check_mic_fine))
        result == MicProbe.Result.Busy -> Finding(name, Health.Bad, stringResource(R.string.voice_wake_no_microphone))
        else -> Finding(name, Health.Bad, stringResource(R.string.voice_wake_muted), stringResource(R.string.check_open_settings), settings)
    }
}

@Composable
private fun recognition(speaker: Speaker): Finding {
    val context = LocalContext.current
    val model = OwnSpeech.toOffer(context, speaker.locale)
    val files = (model ?: ParakeetModel).files
    val name = stringResource(R.string.check_hearing)
    return when {
        OwnSpeech.used(context, speaker.locale) != null -> Finding(name, Health.Good, stringResource(R.string.check_hearing_own))
        files.downloading -> Finding(name, Health.Could, stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)))
        model != null && files.downloaded(context) -> Finding(name, Health.Could, stringResource(R.string.check_hearing_phone), stringResource(R.string.check_turn_on)) { OwnSpeech.pick(context, model) }
        Speech.available(context) -> Finding(name, Health.Could, stringResource(R.string.check_hearing_phone), stringResource(R.string.check_download, files.size(context, files.size))) { files.download(context) }
        else -> Finding(name, Health.Bad, stringResource(R.string.check_hearing_none), stringResource(R.string.check_download, files.size(context, files.size))) { files.download(context) }
    }
}

@Composable
private fun reading(
    session: VoiceSession,
    speaker: Speaker,
): Finding {
    val context = LocalContext.current
    val files = SupertonicModel.files
    val name = stringResource(R.string.check_voice)
    files.changes
    val problem = speaker.problem?.let { stringResource(it) }
    return when {
        problem != null -> Finding(name, Health.Bad, problem, stringResource(R.string.check_download, files.size(context, files.size))) { files.download(context) }
        session.geminiReads -> Finding(name, Health.Good, stringResource(R.string.check_voice_gemini, session.geminiVoice))
        speaker.supertonic(speaker.locale.language) -> Finding(name, Health.Good, stringResource(R.string.check_voice_own))
        files.downloading -> Finding(name, Health.Could, stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)))
        files.downloaded(context) && SupertonicModel.speaks(speaker.locale.language) -> Finding(name, Health.Could, stringResource(R.string.check_voice_phone), stringResource(R.string.check_turn_on)) { files.setOn(context, true) }
        else -> Finding(name, Health.Could, stringResource(R.string.check_voice_phone), stringResource(R.string.check_download, files.size(context, files.size))) { files.download(context) }
    }
}

@Composable
private fun volume(
    context: Context,
    returns: Int,
): Finding? {
    val audio = remember { context.getSystemService(AudioManager::class.java) } ?: return null
    val silent = remember(returns) { audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 }
    if (!silent) return null
    return Finding(stringResource(R.string.check_volume), Health.Bad, stringResource(R.string.check_volume_off), stringResource(R.string.check_volume_up)) {
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2, AudioManager.FLAG_SHOW_UI) }
    }
}

@Composable
private fun agent(session: VoiceSession): Finding {
    val name = stringResource(R.string.check_agent)
    val agent = session.agent ?: session.voiceAgents.firstOrNull()
    return when {
        agent == null -> Finding(name, Health.Bad, stringResource(R.string.check_agent_none))
        session.needsLogin -> Finding(name, Health.Bad, stringResource(R.string.check_agent_login, agent.name))
        session.notice != null -> Finding(name, Health.Could, session.notice.orEmpty())
        else -> Finding(name, Health.Good, stringResource(R.string.check_agent_fine, agent.name))
    }
}

@Composable
private fun screen(context: Context): Finding {
    val name = stringResource(R.string.voice_screen)
    return if (ScreenAgent.on) {
        Finding(name, Health.Good, stringResource(R.string.voice_screen_on))
    } else {
        Finding(name, Health.Bad, stringResource(R.string.voice_screen_off), stringResource(R.string.check_open_settings)) { open(context, ScreenAgent.settings()) }
    }
}

@Composable
private fun wakeWord(session: VoiceSession): Finding {
    val context = LocalContext.current
    val files = WakeWordModel.files
    val name = stringResource(R.string.voice_wake_word)
    files.changes
    WakeVoices.changes
    val status = WakeWordService.status
    return when {
        files.downloading -> Finding(name, Health.Could, stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)))
        session.orb(Orb.WakeWord) && session.orb(Orb.LowEnergy) -> Finding(name, Health.Could, stringResource(R.string.voice_low_energy_resting), stringResource(R.string.check_turn_off)) { (context.applicationContext as App).runtime.useLowEnergy(false) }
        !session.orb(Orb.WakeWord) ->
            Finding(name, Health.Could, stringResource(R.string.check_wake_off, session.wakePhrase.said), stringResource(R.string.check_turn_on)) {
                session.useOrb(Orb.WakeWord, true)
                if (!files.downloaded(context)) files.download(context)
                WakeWordService.sync(context)
            }
        !files.downloaded(context) -> Finding(name, Health.Bad, stringResource(R.string.voice_wake_off), stringResource(R.string.check_download, files.size(context, files.size))) { files.download(context) }
        status == null -> Finding(name, Health.Bad, stringResource(R.string.voice_wake_off), stringResource(R.string.check_start)) { WakeWordService.sync(context) }
        status == R.string.voice_wake_no_microphone || status == R.string.voice_wake_muted || status == R.string.voice_wake_broken -> Finding(name, Health.Bad, stringResource(status))
        status == R.string.voice_wake_saver || status == R.string.voice_wake_call -> Finding(name, Health.Could, stringResource(status))
        session.wakePhrase.own && !WakeVoices.knows(context, session.wakePhrase.word) -> Finding(name, Health.Bad, stringResource(R.string.voice_wake_own_teach, session.wakePhrase.said))
        !WakeVoices.knows(context, session.wakePhrase.word) -> Finding(name, Health.Could, stringResource(R.string.check_wake_teach))
        else -> Finding(name, Health.Good, stringResource(R.string.voice_teach_known))
    }
}

@Composable
private fun gemini(
    context: Context,
    skydive: Skydive,
): Finding {
    val name = stringResource(R.string.check_gemini)
    val check = skydive.keyCheck
    return when {
        !skydive.hasKey -> Finding(name, Health.Could, stringResource(R.string.check_gemini_none), stringResource(R.string.skydive_key_get)) { open(context, Intent(Intent.ACTION_VIEW, KEY_PAGE.toUri())) }
        skydive.checking || check == null -> Finding(name, Health.Could, stringResource(R.string.skydive_key_checking))
        else -> Finding(name, if (check.first) Health.Good else Health.Bad, check.second)
    }
}

@Composable
private fun notifications(
    context: Context,
    returns: Int,
): Finding {
    val name = stringResource(R.string.check_notifications)
    val on = remember(returns) { context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() != false }
    if (on) return Finding(name, Health.Good, stringResource(R.string.check_notifications_fine))
    return Finding(name, Health.Bad, stringResource(R.string.check_notifications_off), stringResource(R.string.check_open_settings)) {
        open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
}

private fun open(
    context: Context,
    intent: Intent,
) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private const val TALK_QUIET_MS = 1_500L
private const val TALK_WAIT_MS = 7_000L
