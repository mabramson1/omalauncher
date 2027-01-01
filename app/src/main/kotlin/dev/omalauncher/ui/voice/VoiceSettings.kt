package dev.omalauncher.ui.voice

import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.ScreenAgent
import dev.omalauncher.Skydive
import dev.omalauncher.VoiceKeyboard
import dev.omalauncher.WakeWordService
import dev.omalauncher.system.AppLanguage
import kotlinx.coroutines.delay
import dev.omalauncher.ui.rememberAskPermission
import dev.omalauncher.system.Headphones
import dev.omalauncher.system.hasPermission
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BelowAnchorStart
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.ConfirmDialog
import dev.omalauncher.ui.ChoicePopup
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.LocalLanding
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.ScreenAccessRow
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.landsAround
import dev.omalauncher.ui.landsOn
import dev.omalauncher.system.ReadAloud
import dev.omalauncher.voice.GeminiVoice
import dev.omalauncher.voice.ModelFiles
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.MicChoice
import dev.omalauncher.voice.OwnSpeech
import dev.omalauncher.voice.ParakeetModel
import dev.omalauncher.voice.Speaker
import dev.omalauncher.voice.SpeakerModel
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.SupertonicModel
import dev.omalauncher.voice.VoicePrint
import dev.omalauncher.voice.TinyAsrModel
import dev.omalauncher.voice.VoiceSession
import dev.omalauncher.voice.WakeLesson
import dev.omalauncher.voice.WakeVoices
import dev.omalauncher.voice.WakeWordModel
import java.util.Locale
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn

@Composable
internal fun VoiceSettings(
    host: Runtime,
    onDismiss: () -> Unit,
) {
    val session = host.voice
    val speaker = host.speaker
    val skydive = host.skydive
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = LocalResources.current
    var returns by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        speaker.warmUp()
        returns++
        onPauseOrDispose {}
    }
    // The engine can't say what it has before it's up.
    val ready = speaker.ready
    val language = session.language
    val launcher = configuration.locales[0]
    val shown = language ?: launcher.language
    val supertonicOn = SupertonicModel.files.changes.let { SupertonicModel.files.used(context) }
    val bySupertonic = supertonicOn && speaker.supertonic(shown)
    val engineLanguages by produceState(emptyList<String>(), ready, returns, supertonicOn) { value = speaker.languages() }
    val languages =
        remember(engineLanguages) {
            (engineLanguages + AppLanguage.supported.map { Locale.forLanguageTag(it).language })
                .distinct()
                .sortedBy { AppLanguage.name(it).lowercase(launcher) }
        }
    val voices by key(shown) { produceState(emptyList<android.speech.tts.Voice>(), ready, returns) { value = speaker.voices(shown) } }
    val locale = speaker.locale
    val reads by key(locale) { produceState(true, ready, returns, supertonicOn) { value = speaker.reads(locale) } }

    fun sample() {
        val locale = speaker.locale
        val text = AppLanguage.stringIn(context, locale, R.string.voice_sample) ?: AppLanguage.name(locale.toLanguageTag())
        speaker.stop()
        speaker.speak(text)
    }

    fun use(
        language: String? = session.language,
        voice: String? = session.voice,
        rate: Float = session.rate,
    ) {
        session.useVoice(language, voice, rate)
        sample()
    }

    val landing = remember { host.voiceLanding.also { host.voiceLanding = null } }
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.voice_voice), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
        CompositionLocalProvider(LocalLanding provides landing) {
        Column(Modifier.heightIn(max = (configuration.screenHeightDp * SCROLL_PART).dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CheckUp(session, speaker, skydive)
            Setting(stringResource(R.string.voice_low_energy)) {
                Row { OnOff(session.orb(Orb.LowEnergy), host::useLowEnergy) }
                BasicText(stringResource(R.string.voice_low_energy_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
            if (skydive != null && ScreenAgent.declared(context)) {
                Section(stringResource(R.string.voice_section_skydive), open = true) {
                    OrbSwitch(session, Orb.Skydive, R.string.skydive_setting, R.string.skydive_setting_hint)
                    if (session.orb(Orb.Skydive)) SkydiveSetting(skydive, host.background, host::addTaskButton)
                    if (session.orb(Orb.Skydive) && skydive.hasKey) LooksInto(host, returns)
                }
            }
            Section(stringResource(R.string.voice_section_speech)) {
                var pickLanguage by remember { mutableStateOf(false) }
                Setting(stringResource(R.string.voice_language)) {
                    Box {
                        Pick(if (language == null) stringResource(R.string.voice_language_launcher, AppLanguage.name(launcher.language)) else AppLanguage.name(language)) { pickLanguage = true }
                        if (pickLanguage) {
                            ChoicePopup(
                                options = listOf<String?>(null) + languages,
                                selected = language,
                                position = BelowAnchorStart,
                                onDismiss = { pickLanguage = false },
                                onPick = { use(language = it, voice = null) },
                                label = { it?.let(AppLanguage::name) ?: resources.getString(R.string.voice_language_launcher, AppLanguage.name(launcher.language)) },
                            )
                        }
                    }
                }

                Recognition(speaker.locale)
                Setting(stringResource(R.string.voice_microphone)) {
                    Row {
                        for ((choice, label) in MICROPHONES) Chip(stringResource(label), if (choice == session.microphone) Palette.accent else Palette.muted) { session.useMicrophone(choice) }
                    }
                    BasicText(stringResource(R.string.voice_microphone_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                }
                Setting(stringResource(R.string.voice_send_after)) {
                    Row {
                        for (ms in VoiceSession.SEND_AFTER) {
                            val label = if (ms == 0L) stringResource(R.string.voice_send_after_off) else stringResource(R.string.voice_seconds, (ms / 1000).toInt())
                            Chip(label, if (ms == session.sendAfter) Palette.accent else Palette.muted) { session.useSendAfter(ms) }
                        }
                    }
                }

                Reading(shown)

                if (skydive != null) GeminiReading(session, skydive) { sample() }

                if (bySupertonic) {
                    SupertonicVoice(session.voice) { use(voice = it) }
                } else if (voices.isNotEmpty()) {
                    var pickVoice by remember { mutableStateOf(false) }
                    // The engine's names (de-de-x-deb-local) say nothing to most. A voice and its online twin
                    // (de-de-x-deb-network) share the number.
                    val labels =
                        remember(voices) {
                            val numbers = HashMap<String, Int>()
                            val count = HashMap<String, Int>()
                            voices.associate { v ->
                                val region = v.locale.getDisplayCountry(launcher).ifEmpty { AppLanguage.name(v.locale.language) }
                                val twin = region + "|" + v.name.substringAfter("-x-", v.name).substringBeforeLast('-')
                                val n = numbers.getOrPut(twin) { (count[region] ?: 0).plus(1).also { count[region] = it } }
                                v.name to (if (v.isNetworkConnectionRequired) "$region $n · ${resources.getString(R.string.voice_online)}" else "$region $n")
                            }
                        }
                    val current = voices.firstOrNull { it.name == session.voice }
                    // A stand-in like Google's "de-DE-language" is left out of the engine's list.
                    val chosen by produceState<String?>(null, voices, current, session.language) {
                        value = if (current != null) null else speaker.current()?.let { v -> labels[v.name] ?: v.locale.getDisplayCountry(launcher).ifEmpty { null } }
                    }
                    val default = chosen?.let { stringResource(R.string.voice_default_named, it) } ?: stringResource(R.string.voice_default)
                    Setting(stringResource(R.string.voice_voice)) {
                        Box {
                            Pick(current?.let { labels[it.name] } ?: default) { pickVoice = true }
                            if (pickVoice) {
                                ChoicePopup(
                                    options = listOf<android.speech.tts.Voice?>(null) + voices,
                                    selected = current,
                                    position = BelowAnchorStart,
                                    onDismiss = { pickVoice = false },
                                    onPick = { use(voice = it?.name) },
                                    label = { v -> v?.let { labels[it.name] } ?: default },
                                    sublabel = { v -> v?.name.orEmpty() },
                                )
                            }
                        }
                    }
                }

                Setting(stringResource(R.string.voice_speed)) {
                    Row {
                        for (r in RATES) {
                            Chip("${r.toString().removeSuffix(".0")}×", if (r == session.rate) Palette.accent else Palette.muted) { use(rate = r) }
                        }
                    }
                }

                if (!reads) {
                    BasicText(stringResource(R.string.voice_no_voice, AppLanguage.name(speaker.locale.language)), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
                }
                BracketAction(stringResource(R.string.voice_tts_settings), Palette.accent) {
                    val settings = Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(settings) }.onFailure { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            if (ScreenAgent.declared(context)) TypingByVoice(session, speaker.locale)
            Section(stringResource(R.string.voice_section_conversation)) {
                Setting(stringResource(R.string.voice_fast)) {
                    Row { OnOff(session.orb(Orb.Fast)) { session.useOrb(Orb.Fast, it) } }
                    BasicText(stringResource(R.string.voice_fast_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                }
                for ((o, name, hint) in CONVERSATION_SWITCHES) OrbSwitch(session, o, name, hint)
                if (session.orb(Orb.History)) HistorySetting(session, host.screenTasks.takeIf { ScreenAgent.declared(context) })
            }
            if (ScreenAgent.declared(context)) {
                Section(stringResource(R.string.voice_section_orb)) {
                    Setting(stringResource(R.string.voice_home_bubble)) {
                        Row {
                            Chip(stringResource(R.string.style_on), if (session.homeBubble) Palette.accent else Palette.muted) { session.showHomeBubble(true) }
                            Chip(stringResource(R.string.style_off), if (session.homeBubble) Palette.muted else Palette.accent) { session.showHomeBubble(false) }
                        }
                    }

                    Setting(stringResource(R.string.voice_screen)) {
                        ScreenAccessRow(stringResource(R.string.voice_screen_on), stringResource(R.string.voice_screen_off), stringResource(R.string.voice_screen_why))
                    }
                    Setting(stringResource(R.string.voice_talk_here)) {
                        Row {
                            OnOff(session.talkHere) { session.useOrb(Orb.Here, it) }
                            if (session.talkHere) {
                                Chip(stringResource(R.string.voice_talk_here_button), Palette.accent) {
                                    runCatching { context.startActivity(ScreenAgent.settings()) }
                                }
                            }
                        }
                        BasicText(stringResource(R.string.voice_talk_here_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                    }
                    if (session.talkHere) {
                        for ((o, name) in ORB_SWITCHES) {
                            Setting(stringResource(name)) { Row { OnOff(session.orb(o)) { session.useOrb(o, it) } } }
                        }
                    }
                    Setting(stringResource(R.string.voice_orb_flash)) { Row { OnOff(session.orb(Orb.Flash)) { session.useOrb(Orb.Flash, it) } } }
                    Setting(stringResource(R.string.voice_orb_awake)) { Row { OnOff(session.orb(Orb.Awake)) { session.useOrb(Orb.Awake, it) } } }
                    Setting(stringResource(R.string.voice_orb_wait)) { Row { OnOff(session.orb(Orb.Wait)) { session.useOrb(Orb.Wait, it) } } }
                    Setting(stringResource(R.string.voice_orb_notes)) { Row { OnOff(session.orb(Orb.Notes)) { session.useOrb(Orb.Notes, it) } } }
                    Setting(stringResource(R.string.voice_orb_shake)) { Row { OnOff(session.orb(Orb.Shake)) { session.useOrb(Orb.Shake, it) } } }
                    Setting(stringResource(R.string.voice_orb_keep_going)) {
                        Row { OnOff(session.orb(Orb.KeepGoing)) { session.useOrb(Orb.KeepGoing, it) } }
                        BasicText(stringResource(R.string.voice_orb_keep_going_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                    }
                    for ((o, name, hint) in SCREEN_EXTRAS) OrbSwitch(session, o, name, hint)
                }
            } else {
                Section(stringResource(R.string.voice_section_orb)) {
                    Setting(stringResource(R.string.voice_home_bubble)) {
                        Row {
                            Chip(stringResource(R.string.style_on), if (session.homeBubble) Palette.accent else Palette.muted) { session.showHomeBubble(true) }
                            Chip(stringResource(R.string.style_off), if (session.homeBubble) Palette.muted else Palette.accent) { session.showHomeBubble(false) }
                        }
                    }
                }
            }
            Section(stringResource(R.string.voice_section_video)) {
                OrbSwitch(session, Orb.Video, R.string.voice_video, R.string.voice_video_hint)
                if (session.orb(Orb.Video)) OrbSwitch(session, Orb.Watch, R.string.voice_watch, R.string.voice_watch_hint)
            }
            Section(stringResource(R.string.voice_section_messages)) { MessagesSetting(session, host.readAloud, host.headphones) }
            Section(stringResource(R.string.voice_section_more)) {
                OrbSwitch(session, Orb.Share, R.string.voice_share, R.string.voice_share_hint)
                if (WakeWordService.declared(context)) WakeWordSetting(session)
            }
            val moved = Orb.entries.filter { it != Orb.Skydive && session.orb(it) != it.default }
            if (moved.isNotEmpty()) ResetSwitches { for (o in moved) if (o == Orb.LowEnergy) host.useLowEnergy(o.default) else session.useOrb(o, o.default) }
        }
        }
    }
}

@Composable
private fun ResetSwitches(onReset: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    BracketAction(stringResource(R.string.voice_reset), Palette.muted, Modifier.offset(x = (-8).dp)) { asking = true }
    if (!asking) return
    ConfirmDialog(stringResource(R.string.voice_reset), stringResource(R.string.voice_reset_message), stringResource(R.string.page_reset_confirm), onDismiss = { asking = false }) {
        asking = false
        onReset()
    }
}

@Composable
private fun Recognition(locale: Locale) {
    val context = LocalContext.current
    val tiny = TinyAsrModel.of(locale)
    val parakeetKnows = ParakeetModel.speaks(locale)
    OnDevice(
        name = stringResource(R.string.voice_recognition),
        phone = stringResource(R.string.voice_recognition_phone),
        models =
            listOfNotNull(
                tiny?.let {
                    val size = it.files.size(context, it.files.size)
                    OwnModel(it.files, stringResource(it.title), stringResource(R.string.voice_tinyasr_about, size), stringResource(R.string.voice_tinyasr_delete, size)) { OwnSpeech.pick(context, it) }
                },
                ParakeetModel.let {
                    val size = it.files.size(context, it.files.size)
                    OwnModel(
                        it.files,
                        stringResource(it.title),
                        stringResource(R.string.voice_parakeet_about, size),
                        stringResource(R.string.voice_parakeet_delete, size),
                        unknownLanguage = if (parakeetKnows) null else stringResource(R.string.voice_parakeet_language, AppLanguage.name(locale.language)),
                    ) { OwnSpeech.pick(context, it) }
                },
            ),
        otherLanguages =
            TinyAsrModel.all.filter { it != tiny }.map {
                val language = Locale.forLanguageTag(it.language).let { l -> l.getDisplayName(l) }
                val size = it.files.size(context, it.files.size)
                OwnModel(it.files, stringResource(it.title), "", stringResource(R.string.voice_tinyasr_delete, "$language, $size")) {}
            },
        onPhone = { OwnSpeech.pick(context, null) },
    )
}

@Composable
private fun Reading(language: String) {
    val context = LocalContext.current
    val model = SupertonicModel
    val size = model.files.size(context, model.files.size)
    OnDevice(
        name = stringResource(R.string.voice_reading),
        phone = stringResource(R.string.voice_reading_phone),
        models =
            listOf(
                OwnModel(
                    model.files,
                    stringResource(R.string.voice_reading_supertonic),
                    stringResource(R.string.voice_supertonic_about, size),
                    stringResource(R.string.voice_supertonic_delete, size),
                    unknownLanguage = if (!model.speaks(AppLanguage.short(language))) stringResource(R.string.voice_supertonic_language, AppLanguage.name(language)) else null,
                ) { model.files.setOn(context, true) },
            ),
        onPhone = { model.files.setOn(context, false) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeminiReading(
    session: VoiceSession,
    skydive: Skydive,
    sample: () -> Unit,
) = Setting(stringResource(R.string.voice_gemini_reads)) {
    Row {
        OnOff(session.geminiReads) {
            session.useGeminiReads(it)
            sample()
        }
    }
    if (session.geminiReads) {
        if (!skydive.hasKey) Note(stringResource(R.string.voice_gemini_reads_no_key), Palette.named("yellow") ?: Palette.accent)
        FlowRow {
            for (v in GeminiVoice.VOICES) {
                Chip(v, if (v == session.geminiVoice) Palette.accent else Palette.muted) {
                    session.useGeminiVoice(v)
                    sample()
                }
            }
        }
    }
    Note(stringResource(R.string.voice_gemini_reads_hint), Palette.muted)
}
private class OwnModel(
    val files: ModelFiles,
    val name: String,
    val about: String,
    val delete: String,
    val unknownLanguage: String? = null,
    val onPick: () -> Unit,
)

@Composable
private fun OnDevice(
    name: String,
    phone: String,
    models: List<OwnModel>,
    otherLanguages: List<OwnModel> = emptyList(),
    onPhone: () -> Unit,
) {
    val context = LocalContext.current
    val (downloaded, missing) = models.partition { m -> remember(m.files, m.files.changes) { m.files.downloaded(context) } }
    val offered = missing.filter { it.unknownLanguage == null || models.size == 1 }
    val choices = downloaded.filter { it.unknownLanguage == null }
    val kept = otherLanguages.filter { m -> remember(m.files, m.files.changes) { m.files.downloaded(context) } }
    val current = choices.firstOrNull { it.files.on(context) }
    Setting(name) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (choices.isEmpty()) {
                BasicText(phone, Modifier.padding(vertical = 6.dp), style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item))
            } else {
                var picking by remember { mutableStateOf(false) }
                Box {
                    Pick(current?.name ?: phone) { picking = true }
                    if (picking) {
                        ChoicePopup(
                            options = choices + null,
                            selected = current,
                            position = BelowAnchorStart,
                            onDismiss = { picking = false },
                            onPick = { it?.onPick?.invoke() ?: onPhone() },
                            label = { it?.name ?: phone },
                        )
                    }
                }
            }
            for (model in downloaded) if (model.files.on(context)) model.unknownLanguage?.let { Note(it, Palette.muted) }
            for (model in downloaded + kept) BracketAction(model.delete, Palette.muted) { model.files.delete(context) }
            for (model in offered) key(model.files) { Download(model) }
            if (offered.any { !it.files.downloading }) {
                val metered = remember { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true }
                if (metered) Note(stringResource(R.string.voice_parakeet_mobile_data), Palette.named("yellow") ?: Palette.accent)
            }
        }
    }
}

@Composable
private fun Download(model: OwnModel) {
    val context = LocalContext.current
    val files = model.files
    Note(model.about, Palette.muted)
    if (files.downloading) {
        val fraction = (files.done.toFloat() / files.size).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(4.dp).clip(LauncherStyle.shape(2.dp)).background(Palette.muted.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Palette.accent))
        }
        Note(
            if (files.checking) stringResource(R.string.voice_parakeet_checking) else stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)),
            Palette.muted,
        )
        BracketAction(stringResource(R.string.voice_parakeet_cancel), Palette.muted) { files.cancel() }
    } else {
        files.error?.let { Note(stringResource(R.string.voice_parakeet_failed, it), Palette.red) }
        BracketAction(stringResource(R.string.voice_parakeet_download), Palette.accent) { files.download(context) }
    }
}

@Composable
private fun SupertonicVoice(
    picked: String?,
    onPick: (String?) -> Unit,
) {
    val resources = LocalResources.current
    fun label(sid: Int) =
        if (sid < SupertonicModel.FEMALE) {
            resources.getString(R.string.voice_female, sid + 1)
        } else {
            resources.getString(R.string.voice_male, sid - SupertonicModel.FEMALE + 1)
        }
    val current = SupertonicModel.sid(picked)
    val default = stringResource(R.string.voice_default_named, label(0))
    var picking by remember { mutableStateOf(false) }
    Setting(stringResource(R.string.voice_voice)) {
        Box {
            Pick(current?.let(::label) ?: default) { picking = true }
            if (picking) {
                ChoicePopup(
                    options = listOf<Int?>(null) + (0 until SupertonicModel.VOICES),
                    selected = current,
                    position = BelowAnchorStart,
                    onDismiss = { picking = false },
                    onPick = { onPick(it?.let(SupertonicModel::voiceName)) },
                    label = { it?.let(::label) ?: default },
                )
            }
        }
    }
}

@Composable
private fun Note(
    text: String,
    color: Color,
) = BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small))

/** 1 is the engine's normal speed. */
private val MICROPHONES = listOf(MicChoice.Auto to R.string.voice_microphone_auto, MicChoice.Phone to R.string.voice_microphone_phone, MicChoice.Headset to R.string.voice_microphone_headset)

private val RATES = listOf(0.8f, 1f, 1.25f, 1.5f)

@Composable
private fun Setting(
    name: String,
    value: @Composable () -> Unit,
) = Column(Modifier.landsOn(name), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    BasicText(name, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
    value()
}

@Composable
private fun TypingByVoice(
    session: VoiceSession,
    locale: Locale,
) = Section(stringResource(R.string.voice_section_typing)) {
    val context = LocalContext.current
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun ready(on: Boolean) {
        if (on && !context.hasPermission(Manifest.permission.RECORD_AUDIO)) mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    OwnSpeech.toOffer(context, locale)?.let { model ->
        Note(stringResource(R.string.voice_keyboard_no_model), Palette.named("yellow") ?: Palette.accent)
        when {
            model.files.downloading -> Note(stringResource(R.string.voice_parakeet_progress, model.files.size(context, model.files.done), model.files.size(context, model.files.size)), Palette.muted)
            model.files.downloaded(context) -> BracketAction(stringResource(R.string.check_turn_on), Palette.accent) { OwnSpeech.pick(context, model) }
            else -> BracketAction(stringResource(R.string.check_download, model.files.size(context, model.files.size)), Palette.accent) { model.files.download(context) }
        }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Setting(stringResource(R.string.voice_typing_mic)) {
            val on = session.orb(Orb.TypingMic)
            Row {
                OnOff(on) {
                    session.useOrb(Orb.TypingMic, it)
                    ready(it)
                }
            }
            if (on) ScreenAccessRow(stringResource(R.string.voice_screen_on), stringResource(R.string.voice_screen_off), stringResource(R.string.voice_screen_why))
            Note(stringResource(R.string.voice_typing_mic_hint), Palette.muted)
        }
    }
    Setting(stringResource(R.string.voice_keyboard_setting)) {
        var on by remember { mutableStateOf(VoiceKeyboard.on(context)) }
        var allowed by remember { mutableStateOf(false) }
        LifecycleResumeEffect(on) {
            allowed = on && VoiceKeyboard.allowed(context)
            onPauseOrDispose {}
        }
        Row {
            OnOff(on) {
                VoiceKeyboard.turn(context, it)
                on = it
                ready(it)
            }
        }
        if (on && allowed) Note(stringResource(R.string.voice_keyboard_ready), Palette.muted)
        if (on) {
            Row {
                if (!allowed) BracketAction(stringResource(R.string.voice_keyboard_allow), Palette.accent) { runCatching { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                if (allowed) BracketAction(stringResource(R.string.voice_keyboard_pick), Palette.accent) { context.getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
            }
        }
        Note(stringResource(R.string.voice_keyboard_hint), Palette.muted)
    }
    Note(stringResource(R.string.voice_typing_commands), Palette.muted)
}

@Composable
private fun WakeWordSetting(session: VoiceSession) {
    val context = LocalContext.current
    val files = WakeWordModel.files
    val downloaded = remember(files.changes) { files.downloaded(context) }
    val on = session.orb(Orb.WakeWord)
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { WakeWordService.sync(context) }
    LaunchedEffect(on, downloaded, session.wakePhrase, WakeVoices.changes, session.onlyMe, SpeakerModel.files.changes) { WakeWordService.sync(context) }
    Setting(stringResource(R.string.voice_wake_word)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                OnOff(on) {
                    session.useOrb(Orb.WakeWord, it)
                    if (it && !downloaded && !files.downloading) files.download(context)
                    if (it && !context.hasPermission(Manifest.permission.RECORD_AUDIO)) mic.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            if (on) {
                if (session.orb(Orb.LowEnergy)) Note(stringResource(R.string.voice_low_energy_resting), Palette.named("yellow") ?: Palette.accent) else WakeWordTry(session.wakePhrase.said)
                PhrasePicker(session)
                if (downloaded && context.hasPermission(Manifest.permission.RECORD_AUDIO)) {
                    WakeVoiceSetting(session.wakePhrase.word, R.string.voice_teach_hint, R.string.voice_teach_known)
                    WakeVoiceSetting(session.wakePhrase.stop, R.string.voice_teach_stop_hint, R.string.voice_teach_stop_known)
                    OnlyMeSetting(session)
                    LockedSetting(session)
                }
                when {
                    files.downloading -> Note(if (files.checking) stringResource(R.string.voice_parakeet_checking) else stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)), Palette.muted)
                    !downloaded -> {
                        files.error?.let { Note(stringResource(R.string.voice_parakeet_failed, it), Palette.red) }
                        BracketAction(stringResource(R.string.voice_parakeet_download), Palette.accent) { files.download(context) }
                    }
                }
            }
            Note(stringResource(R.string.voice_wake_hint, files.size(context, files.size)), Palette.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhrasePicker(session: VoiceSession) {
    val now = session.wakePhrase
    var writing by remember { mutableStateOf(false) }
    val typed = rememberTextFieldState()
    FlowRow {
        for (p in WakeWordModel.phrases) Chip(p.said, if (p == now) Palette.accent else Palette.muted) { session.useWakePhrase(p) }
        Chip(if (now.own) now.said else stringResource(R.string.voice_wake_own), if (now.own) Palette.accent else Palette.muted) { writing = !writing }
    }
    if (writing) {
        BasicTextField(
            state = typed,
            textStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Small),
            cursorBrush = SolidColor(Palette.accent),
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).border(1.dp, Palette.muted, LauncherStyle.shape(6.dp)).padding(8.dp),
        )
        val own = WakeWordModel.own(typed.text.toString())
        Note(stringResource(if (typed.text.isNotBlank() && own == null) R.string.voice_wake_own_bad else R.string.voice_wake_own_hint), Palette.muted)
        if (own != null) {
            if (WakeWordModel.easilyMistaken(own)) Note(stringResource(R.string.voice_wake_own_short), Palette.named("yellow") ?: Palette.accent)
            BracketAction(stringResource(R.string.voice_wake_own_use, own.said), Palette.accent) {
                session.useWakePhrase(own)
                typed.clearText()
                writing = false
            }
        }
    }
    val context = LocalContext.current
    val known = remember(now, WakeVoices.changes) { WakeVoices.knows(context, now.word) }
    if (now.own && !known) Note(stringResource(R.string.voice_wake_own_teach, now.said), Palette.named("yellow") ?: Palette.accent)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessagesSetting(
    session: VoiceSession,
    readAloud: ReadAloud,
    headphones: Headphones,
) {
    val context = LocalContext.current
    val allowed = rememberOnResume { NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName) }
    val microphone = rememberAskPermission(Manifest.permission.RECORD_AUDIO) { WakeWordService.sync(context) }
    LaunchedEffect(session.readsMessages) {
        readAloud.sync()
        WakeWordService.sync(context)
    }
    Setting(stringResource(R.string.voice_messages)) {
        Row {
            OnOff(session.readsMessages) {
                session.useReadsMessages(it)
                if (it && !context.hasPermission(Manifest.permission.RECORD_AUDIO)) microphone()
            }
        }
        Note(stringResource(R.string.voice_messages_hint), Palette.muted)
    }
    if (!session.readsMessages) return
    if (!allowed) {
        Note(stringResource(R.string.voice_messages_access), Palette.named("yellow") ?: Palette.accent)
        BracketAction(stringResource(R.string.check_open_settings), Palette.accent) { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    Setting(stringResource(R.string.voice_messages_from)) {
        FlowRow {
            Chip(stringResource(R.string.voice_messages_everyone), if (session.readsFrom.isEmpty()) Palette.accent else Palette.muted) { session.useReadsFrom(emptySet()) }
            for (name in (session.readsFrom + readAloud.senders).distinct()) {
                val on = name in session.readsFrom
                Chip(name, if (on) Palette.accent else Palette.muted) { session.useReadsFrom(if (on) session.readsFrom - name else session.readsFrom + name) }
            }
        }
        Note(stringResource(R.string.voice_messages_from_hint), Palette.muted)
    }
    HeadphonesSetting(session, headphones)
    BracketAction(stringResource(R.string.read_try), Palette.accent) { readAloud.tryIt() }
    Note(readAloud.tried ?: stringResource(R.string.read_try_hint), if (readAloud.tried == null) Palette.muted else Palette.foreground)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeadphonesSetting(
    session: VoiceSession,
    headphones: Headphones,
) {
    var looks by remember { mutableIntStateOf(0) }
    val nearby = rememberAskPermission(Manifest.permission.BLUETOOTH_CONNECT) { looks++ }
    LaunchedEffect(Unit) {
        while (true) {
            delay(LOOK_AGAIN_MS)
            looks++
        }
    }
    val devices = remember(looks, session.headphones) { headphones.devices() }
    val sees = remember(looks) { headphones.seesKinds }
    Setting(stringResource(R.string.voice_headphones)) {
        FlowRow {
            for (d in devices) Chip(if (d.connected) stringResource(R.string.voice_headphones_here, d.name) else d.name, if (d.counts) Palette.accent else Palette.muted) { session.useHeadphones(d.name, !d.counts) }
        }
        Note(stringResource(R.string.voice_headphones_hint), Palette.muted)
        if (!sees) {
            Note(stringResource(R.string.voice_headphones_nearby), Palette.named("yellow") ?: Palette.accent)
            BracketAction(stringResource(R.string.voice_headphones_allow), Palette.accent) { nearby() }
        }
    }
}

@Composable
private fun <T> rememberOnResume(read: () -> T): T {
    var value by remember { mutableStateOf(read()) }
    LifecycleResumeEffect(Unit) {
        value = read()
        onPauseOrDispose {}
    }
    return value
}

@Composable
private fun LockedSetting(session: VoiceSession) {
    Note(stringResource(R.string.voice_while_locked), Palette.muted)
    Row { OnOff(session.whileLocked, session::useWhileLocked) }
    Note(stringResource(R.string.voice_while_locked_hint), Palette.muted)
}

@Composable
private fun OnlyMeSetting(session: VoiceSession) {
    val context = LocalContext.current
    val files = SpeakerModel.files
    val downloaded = remember(files.changes) { files.downloaded(context) }
    val learned = remember(session.wakePhrase, WakeVoices.changes) { WakeVoices.load(context, session.wakePhrase.word)?.voice != null }
    Note(stringResource(R.string.voice_only_me), Palette.muted)
    Row {
        OnOff(session.onlyMe) {
            session.useOnlyMe(it)
            if (it && !downloaded && !files.downloading) files.download(context)
        }
    }
    Note(stringResource(R.string.voice_only_me_hint, files.size(context, files.size)), Palette.muted)
    if (!session.onlyMe) return
    val warning = Palette.named("yellow") ?: Palette.accent
    when {
        files.downloading -> Note(if (files.checking) stringResource(R.string.voice_parakeet_checking) else stringResource(R.string.voice_parakeet_progress, files.size(context, files.done), files.size(context, files.size)), Palette.muted)
        !downloaded -> {
            files.error?.let { Note(stringResource(R.string.voice_parakeet_failed, it), Palette.red) }
            BracketAction(stringResource(R.string.voice_parakeet_download), Palette.accent) { files.download(context) }
        }
        !learned -> Note(stringResource(R.string.voice_only_me_teach, session.wakePhrase.said), warning)
        else -> Note(stringResource(R.string.voice_only_me_on), Palette.green)
    }
}

@Composable
private fun WakeVoiceSetting(
    word: WakeVoices.Word,
    hint: Int,
    knows: Int,
) {
    val context = LocalContext.current
    val known = remember(word, WakeVoices.changes) { WakeVoices.knows(context, word) }
    var lesson by remember(word) { mutableStateOf<WakeLesson?>(null) }
    val now = lesson
    if (now == null) {
        Note(stringResource(if (known) knows else hint), if (known) Palette.green else Palette.muted)
        Row {
            BracketAction(if (known) stringResource(R.string.voice_teach_again) else stringResource(R.string.voice_teach_word, word.said), Palette.accent) { lesson = WakeLesson(context.applicationContext, word) { lesson = null } }
            if (known) BracketAction(stringResource(R.string.voice_teach_forget), Palette.muted) { WakeVoices.forget(context, word) }
        }
        return
    }
    DisposableEffect(now) {
        WakeWordService.learning = true
        Speech.quiet()
        Speech.claim?.invoke()
        now.start()
        onDispose {
            now.cancel()
            WakeWordService.learning = false
        }
    }
    when (now.step) {
        WakeLesson.Step.Saving -> Note(stringResource(R.string.voice_teach_saving), Palette.accent)
        WakeLesson.Step.NoMicrophone -> Note(stringResource(R.string.voice_wake_no_microphone), Palette.red)
        WakeLesson.Step.Failed -> Note(stringResource(R.string.voice_teach_failed), Palette.red)
        else -> {
            BasicText(stringResource(R.string.voice_teach_say, word.said, now.taken + 1, VoicePrint.TAKES), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(LauncherStyle.shape(2.dp)).background(Palette.muted.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(now.level).fillMaxHeight().background(Palette.accent))
            }
            when (now.step) {
                WakeLesson.Step.Again -> Note(stringResource(R.string.voice_teach_unclear), Palette.named("yellow") ?: Palette.accent)
                WakeLesson.Step.Different -> Note(stringResource(R.string.voice_teach_different), Palette.named("yellow") ?: Palette.accent)
                else -> Note(stringResource(R.string.voice_teach_vary), Palette.muted)
            }
        }
    }
    BracketAction(stringResource(R.string.voice_parakeet_cancel), Palette.muted) { lesson = null }
}

@Composable
private fun WakeWordTry(phrase: String) {
    val before = remember(phrase) { WakeWordService.tries }
    DisposableEffect(Unit) {
        Speech.quiet()
        WakeWordService.trying = true
        onDispose { WakeWordService.trying = false }
    }
    val heard = WakeWordService.tries - before
    val status = WakeWordService.status
    when {
        heard > 0 -> Note(stringResource(R.string.voice_wake_heard, heard), Palette.green)
        status == R.string.voice_wake_listening -> Note(stringResource(status, phrase), Palette.accent)
        status != null -> Note(stringResource(status), Palette.named("yellow") ?: Palette.accent)
        else -> Note(stringResource(R.string.voice_wake_off), Palette.muted)
    }
}

private const val SCROLL_PART = 0.7f

private const val LOOK_AGAIN_MS = 2_000L

internal val SCREEN_EXTRAS =
    listOf(
        Triple(Orb.Warm, R.string.voice_orb_warm, R.string.voice_orb_warm_hint),
        Triple(Orb.Game, R.string.voice_orb_game, R.string.voice_orb_game_hint),
        Triple(Orb.Solver, R.string.voice_orb_solver, R.string.voice_orb_solver_hint),
        Triple(Orb.AutoNotes, R.string.voice_orb_auto_notes, R.string.voice_orb_auto_notes_hint),
        Triple(Orb.Undo, R.string.voice_orb_undo, R.string.voice_orb_undo_hint),
        Triple(Orb.FastPath, R.string.voice_orb_fast_path, R.string.voice_orb_fast_path_hint),
    )

internal val CONVERSATION_SWITCHES =
    listOf(
        Triple(Orb.Quick, R.string.voice_quick, R.string.voice_quick_hint),
        Triple(Orb.Learn, R.string.voice_learn, R.string.voice_learn_hint),
        Triple(Orb.Handoff, R.string.voice_handoff, R.string.voice_handoff_hint),
        Triple(Orb.AutoModel, R.string.voice_auto_model, R.string.voice_auto_model_hint),
        Triple(Orb.Conversation, R.string.voice_conversation, R.string.voice_conversation_hint),
        Triple(Orb.BargeIn, R.string.voice_barge_in, R.string.voice_barge_in_hint),
        Triple(Orb.CheckIn, R.string.voice_check_in, R.string.voice_check_in_hint),
        Triple(Orb.LiveReply, R.string.voice_live_reply, R.string.voice_live_reply_hint),
        Triple(Orb.History, R.string.voice_history, R.string.voice_history_hint),
    )

@Composable
private fun Section(
    title: String,
    open: Boolean = false,
    content: @Composable () -> Unit,
) {
    val landing = LocalLanding.current
    var shown by rememberSaveable(title, landing) { mutableStateOf(open || landing?.within == title) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText((if (shown) "▾ " else "▸ ") + title, Modifier.landsAround(title).fillMaxWidth().clickable { shown = !shown }.padding(vertical = 4.dp), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))
        if (shown) content()
    }
}

@Composable
private fun OrbSwitch(
    session: VoiceSession,
    o: Orb,
    name: Int,
    hint: Int,
) = Setting(stringResource(name)) {
    Row { OnOff(session.orb(o)) { session.useOrb(o, it) } }
    BasicText(stringResource(hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
}

internal val ORB_SWITCHES =
    listOf(
        Orb.Screen to R.string.voice_orb_screen,
        Orb.Caption to R.string.voice_orb_caption,
        Orb.FollowUp to R.string.voice_orb_follow_up,
        Orb.Brief to R.string.voice_orb_brief,
        Orb.DoubleStop to R.string.voice_orb_double_stop,
    )

@Composable
private fun OnOff(
    on: Boolean,
    set: (Boolean) -> Unit,
) {
    Chip(stringResource(R.string.style_on), if (on) Palette.accent else Palette.muted) { set(true) }
    Chip(stringResource(R.string.style_off), if (on) Palette.muted else Palette.accent) { set(false) }
}

@Composable
private fun Pick(
    text: String,
    onClick: () -> Unit,
) = BasicText(
    "$text ▾",
    Modifier.clip(LauncherStyle.shape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
    style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item),
)
