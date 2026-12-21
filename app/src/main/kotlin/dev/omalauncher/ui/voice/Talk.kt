package dev.omalauncher.ui.voice

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.omalauncher.system.hasPermission
import dev.omalauncher.voice.Lead
import dev.omalauncher.voice.Speech
import dev.omalauncher.voice.SpokenStop
import dev.omalauncher.voice.VoiceSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun rememberTalk(
    session: VoiceSession,
    speech: Speech,
    waitStop: Long = QUIET_STOP_MS,
    ask: (String) -> Unit = session::ask,
): () -> Unit {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    fun listen() {
        // The reply still coming would be read aloud into the microphone.
        session.hush()
        // Android's recognizers' own end of speech cuts in at a breath.
        val after = session.sendAfter.takeIf { it > 0 } ?: QUIET_STOP_MS
        speech.start(hold = true, quietStop = after, waitStop = waitStop) { heard -> if (heard.isNotBlank()) ask(heard) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) listen() }
    return {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (speech.listening) {
            speech.stop()
        } else if (context.hasPermission(Manifest.permission.RECORD_AUDIO)) {
            listen()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
internal fun rememberHandsFree(
    session: VoiceSession,
    speech: Speech,
    waitStop: Long = HANDS_FREE_WAIT_MS,
    ask: (String) -> Unit = session::ask,
): (Lead?) -> Unit {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    return { lead ->
        if (context.hasPermission(Manifest.permission.RECORD_AUDIO)) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            session.hush()
            val mustBeCalled = lead?.called == true && speech.keepsLead
            speech.start(hold = true, quietStop = session.sendAfter.takeIf { it > 0 } ?: HANDS_FREE_QUIET_MS, waitStop = waitStop, lead = lead, clean = { if (mustBeCalled) SpokenStop.afterTheCall(it).orEmpty() else SpokenStop.unnamed(it) }) { heard -> if (heard.isNotBlank()) ask(heard) }
        } else {
            lead?.drop()
        }
    }
}

@Composable
internal fun WakeAndStop(
    session: VoiceSession,
    speech: Speech,
    awake: Boolean,
    listen: (Lead?) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val now by rememberUpdatedState(listen)
    LaunchedEffect(session, session.woken, awake, session.agent != null) {
        val lead = session.woken ?: return@LaunchedEffect
        if (!awake || session.agent == null) return@LaunchedEffect
        session.woken = null
        now(lead)
    }
    LaunchedEffect(session, speech) {
        snapshotFlow { if (speech.listening && (session.busy || session.approvals.isNotEmpty())) speech.text else "" }.collectLatest { said ->
            if (!SpokenStop.firm(said)) return@collectLatest
            delay(NOTHING_MORE_MS)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            speech.cancel()
            session.ask(said)
        }
    }
}

private const val QUIET_STOP_MS = 30_000L
private const val HANDS_FREE_QUIET_MS = 1_500L
private const val HANDS_FREE_WAIT_MS = 7_000L
private const val NOTHING_MORE_MS = 400L
