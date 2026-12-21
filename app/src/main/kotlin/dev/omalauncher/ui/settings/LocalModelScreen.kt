package dev.omalauncher.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.llm.LocalModel
import dev.omalauncher.llm.LocalModelSpec
import dev.omalauncher.llm.ModelState
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun LocalModelScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val model = runtime.localModel
    val style = runtime.style
    var wifiOnly by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        model.refresh()
        model.watch()
        onPauseOrDispose { model.stopWatching() }
    }
    OverlayPanel(stringResource(R.string.llm_title), onDismiss, contentWidth = ReadingWidth) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Muted(stringResource(R.string.llm_intro))
            if (!model.inBuild) {
                BasicText(stringResource(R.string.llm_not_in_build), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
                return@Column
            }
            SwitchRow(stringResource(R.string.llm_wifi_only), stringResource(R.string.llm_wifi_hint), wifiOnly, turnOn = { wifiOnly = true }, turnOff = { wifiOnly = false })
            for (spec in model.catalog) ModelCard(model, spec, wifiOnly)
            val active = model.active
            if (active != null && model.states[active.id] is ModelState.Ready) {
                Spacer(Modifier.height(8.dp))
                val scrubs = LauncherStyle.style[Style.SCRUB_PHI]
                val local = LauncherStyle.style[Style.SCRUB_PHI_LOCAL]
                SwitchRow(
                    stringResource(R.string.llm_scrub),
                    stringResource(if (!scrubs) R.string.llm_scrub_needs else if (local) R.string.llm_scrub_on else R.string.llm_scrub_off),
                    local && scrubs,
                    turnOn = { style.update { it.with(Style.SCRUB_PHI_LOCAL, true) } },
                    turnOff = { style.update { it.with(Style.SCRUB_PHI_LOCAL, false) } },
                )
                LinuxCard(model)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCard(
    model: LocalModel,
    spec: LocalModelSpec,
    wifiOnly: Boolean,
) {
    val context = LocalContext.current
    val state = model.states[spec.id] ?: ModelState.Absent
    val inUse = model.activeId == spec.id
    val size = { bytes: Long -> Formatter.formatShortFileSize(context, bytes) }
    val percent = { done: Long, total: Long -> if (total <= 0) 0 else (done * 100 / total).toInt() }
    val (status, color) =
        when (state) {
            ModelState.Absent -> stringResource(R.string.llm_state_absent) to Palette.muted
            is ModelState.Downloading ->
                if (state.waiting) {
                    stringResource(R.string.llm_state_waiting, size(state.done), size(state.total)) to Palette.muted
                } else {
                    stringResource(R.string.llm_state_downloading, percent(state.done, state.total), size(state.done), size(state.total)) to Palette.accent
                }
            is ModelState.Verifying -> stringResource(R.string.llm_state_verifying, percent(state.done, state.total)) to Palette.accent
            is ModelState.Damaged ->
                if (state.files == 0) stringResource(R.string.llm_state_unchecked) to Palette.muted else stringResource(R.string.llm_state_damaged, state.files) to Palette.red
            ModelState.Downloaded -> stringResource(R.string.llm_state_downloaded) to Palette.muted
            ModelState.Checking -> stringResource(R.string.llm_state_checking) to Palette.accent
            is ModelState.Ready -> {
                val speed = String.format(Locale.getDefault(), "%.0f", state.tokensPerSecond)
                (if (inUse) stringResource(R.string.llm_in_use) + " · " else "") + stringResource(R.string.llm_state_ready, speed) to Palette.green
            }
            is ModelState.Failed -> stringResource(R.string.llm_state_failed, state.reason) to Palette.red
        }
    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(spec.name, style = Mono.copy(fontSize = TextSize.Item))
        BasicText(stringResource(R.string.llm_about, size(spec.bytes), spec.license), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(status, style = Mono.copy(color = color, fontSize = TextSize.Small))
        FlowRow(Modifier.offset(x = (-8).dp)) {
            when (state) {
                ModelState.Absent -> BracketAction(stringResource(R.string.llm_download), Palette.accent) { model.download(spec, wifiOnly) }
                is ModelState.Downloading -> BracketAction(stringResource(R.string.llm_cancel), Palette.red) { model.cancel(spec) }
                is ModelState.Damaged ->
                    if (state.files == 0) {
                        BracketAction(stringResource(R.string.llm_check_files), Palette.accent) { model.verify(spec) }
                    } else {
                        BracketAction(stringResource(R.string.llm_download), Palette.accent) { model.download(spec, wifiOnly) }
                    }
                ModelState.Downloaded, is ModelState.Failed -> BracketAction(stringResource(R.string.llm_test), Palette.accent) { model.check(spec) }
                is ModelState.Ready ->
                    if (inUse) {
                        BracketAction(stringResource(R.string.llm_stop), Palette.red) { model.turnOff() }
                    } else {
                        BracketAction(stringResource(R.string.llm_use), Palette.accent) { model.turnOn(spec) }
                    }
                is ModelState.Verifying, ModelState.Checking -> Unit
            }
            if (state !is ModelState.Absent && state !is ModelState.Checking && state !is ModelState.Verifying) {
                BracketAction(stringResource(R.string.llm_delete), Palette.red) { model.delete(spec) }
            }
        }
    }
}

@Composable
private fun LinuxCard(model: LocalModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.llm_copied)
    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(stringResource(R.string.llm_linux), style = Mono.copy(fontSize = TextSize.Item))
        Muted(stringResource(R.string.llm_linux_hint, LocalModel.BASE))
        BracketAction(stringResource(R.string.llm_copy), Palette.accent, Modifier.offset(x = (-8).dp)) {
            scope.launch {
                val key = withContext(Dispatchers.IO) { model.key }
                val text = "export OPENAI_BASE_URL=${LocalModel.BASE}\nexport OPENAI_API_KEY=$key\nexport OPENAI_MODEL=${model.activeId}\n"
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun Muted(text: String) = BasicText(text, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))

@Composable
internal fun localModelStatus(runtime: Runtime): String = runtime.localModel.active?.let { stringResource(R.string.llm_subtitle_on, it.name) } ?: stringResource(R.string.llm_subtitle_off)
