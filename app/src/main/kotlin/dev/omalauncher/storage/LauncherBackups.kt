package dev.omalauncher.storage

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.linux.Bootstrap
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.run
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface BackupState {
    data object Idle : BackupState

    data object Exporting : BackupState

    data object Importing : BackupState

    data object Exported : BackupState

    data class Imported(
        val files: Int,
        val linux: LinuxImport,
    ) : BackupState

    data object NotABackup : BackupState

    data class Failed(
        val message: String,
    ) : BackupState
}

enum class LinuxImport { None, Installing, AlreadySetUp }

class LauncherBackups(
    private val context: Context,
    private val proot: Proot,
    private val bootstrap: Bootstrap,
    private val scope: CoroutineScope,
    private val installLinux: () -> Unit,
) {
    var state by mutableStateOf<BackupState>(BackupState.Idle)
        private set

    val busy get() = state == BackupState.Exporting || state == BackupState.Importing

    private val backup get() = Backup(LauncherData.guestDataDirs(context), Proot.GUEST_HOME.removePrefix("/"))

    val dataCommand get() = Backup.dataCommand(DOWNLOAD_DATA, LauncherData.guestDataDirs(context).map { it.first })

    val linuxCommand get() = Backup.linuxCommand(DOWNLOAD_LINUX)

    fun dismiss() {
        if (!busy) state = BackupState.Idle
    }

    fun export(
        uri: Uri,
        linux: Boolean,
    ) = job(BackupState.Exporting) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("can't write $uri")
        out.use { stream ->
            if (!linux) {
                backup.export(stream)
            } else {
                val name = "omalauncher-export-${System.currentTimeMillis()}.tar.gz"
                val file = proot.hostFile("/tmp/$name")
                try {
                    val log = ArrayList<String>()
                    val code = proot.run(Backup.linuxCommand("/tmp/$name")) { if (log.size < 20) log += it }
                    check(code == 0 || code == 1) { log.joinToString("\n").ifBlank { "tar exited with $code" } }
                    file.inputStream().use { it.copyTo(stream, 1 shl 16) }
                } finally {
                    file.delete()
                }
            }
        }
        BackupState.Exported
    }

    fun import(uri: Uri) =
        job(BackupState.Importing) {
            val archive = File(context.cacheDir, "import.tar.gz")
            try {
                (context.contentResolver.openInputStream(uri) ?: error("can't read $uri")).use { input ->
                    archive.outputStream().use { input.copyTo(it, 1 shl 16) }
                }
                val imported = backup.import(archive, File(context.filesDir, "import-staging"))
                if (imported.dirs.isEmpty() && !imported.linux) return@job BackupState.NotABackup
                val linux =
                    when {
                        !imported.linux -> LinuxImport.None
                        bootstrap.useTarball(archive) -> LinuxImport.Installing
                        else -> LinuxImport.AlreadySetUp
                    }
                if (linux == LinuxImport.Installing) withContext(Dispatchers.Main) { installLinux() }
                BackupState.Imported(imported.files, linux)
            } finally {
                archive.delete()
            }
        }

    private fun job(
        working: BackupState,
        work: suspend () -> BackupState,
    ) {
        if (busy) return
        state = working
        scope.launch {
            state =
                try {
                    withContext(Dispatchers.IO) { work() }
                } catch (e: Exception) {
                    Log.w(TAG, "backup failed", e)
                    BackupState.Failed(e.message ?: e.toString())
                }
        }
    }

    companion object {
        private const val TAG = "backup"
        const val DOWNLOAD_DATA = "/sdcard/Download/omalauncher-backup.tar.gz"
        const val DOWNLOAD_LINUX = "/sdcard/Download/omalauncher-linux.tar.gz"
    }
}
