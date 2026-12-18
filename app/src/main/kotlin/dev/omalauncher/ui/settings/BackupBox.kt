package dev.omalauncher.ui.settings

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.DateUtils
import android.text.format.Formatter
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.MainActivity
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.storage.BackupState
import dev.omalauncher.storage.LauncherBackups
import dev.omalauncher.storage.LinuxImport
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.CodeBlock
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupBox(
    runtime: Runtime,
    linux: Boolean,
) {
    val context = LocalContext.current
    val backups = runtime.backups
    var withLinux by remember { mutableStateOf(false) }
    var showCommands by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri -> uri?.let { backups.export(it, withLinux) } }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(backups::import) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(backups::autoTo) }
    val original = remember { context.packageManager.getLaunchIntentForPackage(ORIGINAL)?.takeIf { context.packageName != ORIGINAL } }
    var openAfterPick by remember { mutableStateOf(false) }
    val watchFolder =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(backups::watchImports)
            if (uri != null && openAfterPick) original?.let { runCatching { context.startActivity(it) } }
            openAfterPick = false
        }
    LifecycleResumeEffect(Unit) {
        backups.lookForImport()
        onPauseOrDispose {}
    }
    Column(Modifier.padding(top = 8.dp).card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.settings_backup), style = Mono.copy(fontSize = TextSize.Item))
        BasicText(stringResource(R.string.settings_backup_subtitle), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        if (original != null) {
            BasicText(stringResource(R.string.settings_backup_bring), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Body))
            val found = backups.found
            if (found != null && !backups.busy) {
                Status(stringResource(R.string.settings_backup_found, found.name, DateUtils.getRelativeTimeSpanString(found.modified).toString(), Formatter.formatShortFileSize(context, found.size)), Palette.foreground)
            }
            val folder = backups.watchedFolder
            Status(if (folder == null) stringResource(R.string.settings_backup_bring_pick) else stringResource(R.string.settings_backup_bring_steps, folderName(folder)), Palette.muted)
            FlowRow(Modifier.offset(x = (-8).dp)) {
                if (found != null && !backups.busy) BracketAction(stringResource(R.string.settings_backup_import_found), Palette.accent) { backups.importFound(found) }
                BracketAction(stringResource(R.string.settings_backup_open_original), if (found == null) Palette.accent else Palette.muted) {
                    if (folder == null) {
                        openAfterPick = true
                        watchFolder.launch(downloads)
                    } else {
                        runCatching { context.startActivity(original) }
                    }
                }
                if (folder != null) BracketAction(stringResource(R.string.settings_backup_bring_folder), Palette.muted) { watchFolder.launch(folder) }
            }
        }
        val state = backups.state
        when (state) {
            BackupState.Idle -> {}
            BackupState.Exporting -> Status(stringResource(R.string.settings_backup_exporting), Palette.foreground)
            BackupState.Importing -> Status(stringResource(R.string.settings_backup_importing), Palette.foreground)
            BackupState.Exported -> Status(stringResource(R.string.settings_backup_exported), Palette.accent)
            BackupState.NotABackup -> Status(stringResource(R.string.settings_backup_not_a_backup), Palette.red)
            is BackupState.Failed -> Status(stringResource(R.string.settings_backup_failed, state.message), Palette.red)
            is BackupState.Imported ->
                Status(
                    when (state.linux) {
                        LinuxImport.None -> stringResource(R.string.settings_backup_imported, state.files)
                        LinuxImport.Installing -> stringResource(R.string.settings_backup_imported_linux, state.files)
                        LinuxImport.AlreadySetUp -> stringResource(R.string.settings_backup_imported_linux_kept, state.files)
                    },
                    Palette.accent,
                )
        }
        FlowRow(Modifier.offset(x = (-8).dp)) {
            if (!backups.busy) {
                BracketAction(stringResource(R.string.settings_backup_export), Palette.accent) {
                    withLinux = false
                    export.launch("omalauncher-backup.tar.gz")
                }
                if (linux) {
                    BracketAction(stringResource(R.string.settings_backup_export_linux), Palette.accent) {
                        withLinux = true
                        export.launch("omalauncher-linux.tar.gz")
                    }
                }
                BracketAction(stringResource(R.string.settings_backup_import), Palette.accent) { import.launch(arrayOf("*/*")) }
            }
            if ((state as? BackupState.Imported)?.linux == LinuxImport.None) {
                BracketAction(stringResource(R.string.settings_backup_restart), Palette.accent) { restart(context) }
            }
            BracketAction(stringResource(R.string.settings_backup_from_older), Palette.muted) { showCommands = !showCommands }
        }
        val folder = backups.autoFolder
        if (folder == null) {
            Status(stringResource(R.string.settings_backup_daily_off), Palette.muted)
        } else {
            Status(stringResource(R.string.settings_backup_daily_on, folderName(folder), LauncherBackups.AUTO_KEEP), Palette.foreground)
            backups.lastAuto?.let { Status(stringResource(R.string.settings_backup_daily_last, it.toString()), Palette.muted) }
            backups.autoFailed?.let { Status(stringResource(R.string.settings_backup_daily_failed, it), Palette.red) }
        }
        FlowRow(Modifier.offset(x = (-8).dp)) {
            BracketAction(stringResource(if (folder == null) R.string.settings_backup_daily_start else R.string.settings_backup_daily_folder), Palette.accent) { pickFolder.launch(folder) }
            if (folder != null) BracketAction(stringResource(R.string.settings_backup_daily_stop), Palette.muted) { backups.autoTo(null) }
        }
        if (showCommands) {
            BasicText(stringResource(R.string.settings_backup_from_older_text), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            for (command in listOf(backups.dataCommand, backups.linuxCommand)) {
                CodeBlock(command)
                BracketAction(stringResource(R.string.settings_backup_copy), Palette.muted, Modifier.offset(x = (-8).dp)) {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, command))
                }
            }
        }
    }
}

@Composable
private fun Status(
    text: String,
    color: androidx.compose.ui.graphics.Color,
) = BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small))

private const val ORIGINAL = "dev.omalauncher"

private val downloads: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")

private fun folderName(tree: Uri): String = runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "/" } }.getOrDefault(tree.toString())

private fun restart(context: Context) {
    val start = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    val pending = PendingIntent.getActivity(context, 0, start, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
    context.getSystemService(AlarmManager::class.java).set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 500, pending)
    android.os.Process.killProcess(android.os.Process.myPid())
}
