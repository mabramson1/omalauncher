package dev.omalauncher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.agentInvocation
import dev.omalauncher.storage.LauncherBackups
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.KeyIndicated
import dev.omalauncher.ui.LauncherDirection
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.linux.agentPrompt
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.voice.Orb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class ShareActivity : ComponentActivity() {
    private val runtime get() = (application as App).runtime

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (application !is App) return finish()
        val shared = Shared.from(intent) ?: return finish()
        val names = shared.uris.map(::nameOf)
        val backup = shared.uris.singleOrNull()?.takeIf { LauncherBackups.looksLikeBackup(names.single()) }
        setContent {
            KeyIndicated {
                LauncherDirection {
                    var asking by remember { mutableStateOf(backup == null) }
                    if (asking) {
                        ShareDialog(
                            shared,
                            names,
                            scrubbed = runtime.style.style[Style.SCRUB_PHI],
                            onDismiss = ::finish,
                            onComputer = shared.text?.takeIf { runtime.style.style[Style.LINK_PHONE] }?.let { text -> { toComputer(text) } },
                            onVoice = if (runtime.voice.orb(Orb.Share) && runtime.voice.canTalk) { ask -> toVoice(shared, names, ask) } else null,
                        ) { ask -> send(shared, names, ask) }
                    } else if (backup != null) {
                        ImportDialog(names.single(), onDismiss = ::finish, onAsk = { asking = true }) { importBackup(backup) }
                    }
                }
            }
        }
    }

    private fun importBackup(uri: Uri) {
        lifecycleScope.launch {
            val copy = File(cacheDir, "shared-backup.tar.gz")
            val ok =
                withContext(Dispatchers.IO) {
                    runCatching { (contentResolver.openInputStream(uri) ?: error("can't read $uri")).use { input -> copy.outputStream().use { input.copyTo(it, 1 shl 16) } } }
                        .onFailure { Log.w("share", "couldn't read the backup", it) }
                        .isSuccess
                }
            if (ok) {
                runtime.backups.importCopied(copy)
                runtime.openSettings()
            }
            finish()
        }
    }

    private fun toVoice(
        shared: Shared,
        names: List<String>,
        ask: String,
    ) {
        val voice = runtime.voice
        lifecycleScope.launch {
            listOfNotNull(shared.subject, shared.text).joinToString("\n").takeIf { it.isNotBlank() }?.let(voice::attachText)
            val pictures = shared.uris.filter { runCatching { contentResolver.getType(it) }.getOrNull()?.startsWith("image/") == true }
            for (uri in pictures) voice.attachPicture(uri, contentResolver.getType(uri))
            val others = shared.uris.filter { it !in pictures }
            if (others.isNotEmpty()) {
                val paths = withContext(Dispatchers.IO) { copyIn(Shared(null, null, others), others.map(::nameOf)) }
                if (paths.isNotEmpty()) voice.attachText("Shared files, in this Linux:\n" + paths.joinToString("\n"))
            }
            snapshotFlow { voice.attaching }.first { it == 0 }
            if (ask.isBlank()) {
                runtime.openVoice()
            } else {
                voice.wake()
                voice.askWhenAttached(ask)
                runtime.backToVoice()
            }
            finish()
        }
    }

    private fun toComputer(text: String) {
        runtime.computerLink.sendClip(listOfNotNull(Shared.from(intent)?.subject, text).joinToString("\n"))
        Toast.makeText(this, R.string.share_to_computer_sent, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun send(
        shared: Shared,
        names: List<String>,
        ask: String,
    ) {
        val agent = runtime.agents.default
        if (agent == null) {
            runtime.openSettings(SettingsPage.Agents)
            return finish()
        }
        lifecycleScope.launch {
            val paths = withContext(Dispatchers.IO) { copyIn(shared, names) }
            val prompt = Shared.prompt(ask, shared.subject, shared.text, paths)
            runtime.terminal("${agentInvocation(agent.bin, runtime.agentPrompt(prompt))}; exec bash", agent.name, agent)
            finish()
        }
    }

    private fun copyIn(
        shared: Shared,
        names: List<String>,
    ): List<String> {
        val needsFolder = shared.uris.isNotEmpty() || (shared.text?.length ?: 0) > Shared.INLINE_TEXT
        if (!needsFolder) return emptyList()
        val guestDir = "${Proot.GUEST_DOWNLOADS}/shared/${LocalDateTime.now().format(STAMP)}"
        val dir = runtime.proot.guestFile(guestDir) ?: return emptyList()
        dir.mkdirs()
        val out = ArrayList<String>()
        shared.text?.takeIf { it.length > Shared.INLINE_TEXT }?.let {
            File(dir, "shared.txt").writeText(it)
            out += "$guestDir/shared.txt"
        }
        for ((uri, name) in shared.uris.zip(names)) {
            val file = File(dir, safeName(name))
            try {
                contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: continue
                out += "$guestDir/${file.name}"
            } catch (e: Exception) {
                Log.w("share", "couldn't copy $uri", e)
            }
        }
        return out
    }

    private fun nameOf(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    private companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")

        fun safeName(name: String) = name.replace(Regex("[/\\\\\u0000]"), "_").take(120).ifBlank { "file" }
    }
}

data class Shared(
    val text: String?,
    val subject: String?,
    val uris: List<Uri>,
) {
    companion object {
        const val INLINE_TEXT = 8_000
        private const val DEFAULT_ASK = "Look at what I shared and tell me what matters in it."

        fun from(intent: Intent): Shared? {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
            val uris =
                when (intent.action) {
                    Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                    Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                    else -> return null
                }
            return if (text == null && uris.isEmpty()) null else Shared(text, subject, uris)
        }

        fun prompt(
            ask: String,
            subject: String?,
            text: String?,
            paths: List<String>,
        ): String =
            buildString {
                append(ask.trim().ifEmpty { DEFAULT_ASK })
                subject?.let { append("\n\nSubject: ").append(it) }
                if (text != null && text.length <= INLINE_TEXT) append("\n\nShared text:\n").append(text)
                if (paths.isNotEmpty()) append("\n\nShared files, in this Linux:\n").append(paths.joinToString("\n"))
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareDialog(
    shared: Shared,
    names: List<String>,
    scrubbed: Boolean,
    onDismiss: () -> Unit,
    onComputer: (() -> Unit)?,
    onVoice: ((String) -> Unit)?,
    onSend: (String) -> Unit,
) {
    var ask by remember { mutableStateOf("") }
    val chips = listOf(R.string.share_summarize, R.string.share_points, R.string.share_explain, R.string.share_reply).map { stringResource(it) }
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.share_title), style = Mono.copy(fontSize = TextSize.Title))
        val preview = listOfNotNull(shared.subject, shared.text?.take(PREVIEW)).joinToString(" · ") + names.joinToString(", ").let { if (it.isEmpty()) "" else (if (shared.text != null || shared.subject != null) "\n" else "") + it }
        BasicText(preview, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 4, overflow = TextOverflow.Ellipsis)
        BasicTextField(
            value = ask,
            onValueChange = { ask = it },
            textStyle = Mono.copy(fontSize = TextSize.Item),
            cursorBrush = SolidColor(Palette.accent),
            decorationBox = { inner ->
                if (ask.isEmpty()) BasicText(stringResource(R.string.share_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item))
                inner()
            },
            modifier = Modifier.fillMaxWidth().clip(LauncherStyle.shape(8.dp)).background(Palette.background).padding(horizontal = 10.dp, vertical = 10.dp),
        )
        FlowRow(Modifier.offset(x = (-8).dp)) {
            for (c in chips) BracketAction(c, Palette.accent) { ask = c }
        }
        if (scrubbed) BasicText(stringResource(R.string.share_scrubbed), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.store_cancel), Palette.muted, onClick = onDismiss)
            if (onComputer != null) BracketAction(stringResource(R.string.share_to_computer), Palette.muted, onClick = onComputer)
            if (onVoice != null) BracketAction(stringResource(R.string.share_to_voice), Palette.accent) { onVoice(ask) }
            BracketAction(stringResource(R.string.share_send), Palette.accent) { onSend(ask) }
        }
    }
}

@Composable
private fun ImportDialog(
    name: String,
    onDismiss: () -> Unit,
    onAsk: () -> Unit,
    onImport: () -> Unit,
) {
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.share_import_title), style = Mono.copy(fontSize = TextSize.Title))
        BasicText(name, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(stringResource(R.string.share_import_body), style = Mono.copy(fontSize = TextSize.Body))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.share_ask_instead), Palette.muted, onClick = onAsk)
            BracketAction(stringResource(R.string.share_import), Palette.accent, onClick = onImport)
        }
    }
}

private const val PREVIEW = 200
