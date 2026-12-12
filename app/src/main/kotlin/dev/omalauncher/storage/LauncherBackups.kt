package dev.omalauncher.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.core.content.edit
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
import java.time.LocalDate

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

    val busy get() = state == BackupState.Exporting || state == BackupState.Importing || autoRunning

    private val prefs = context.getSharedPreferences("backups", Context.MODE_PRIVATE)

    var autoFolder by mutableStateOf(prefs.getString(AUTO_FOLDER, null)?.let(Uri::parse))
        private set

    var lastAuto by mutableStateOf(prefs.getString(AUTO_LAST, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
        private set

    var autoFailed by mutableStateOf<String?>(null)
        private set

    private var autoRunning by mutableStateOf(false)

    data class Found(
        val uri: String,
        val name: String,
        val modified: Long,
        val size: Long,
    )

    var importFolder by mutableStateOf(prefs.getString(IMPORT_FOLDER, null)?.let(Uri::parse))
        private set

    val watchedFolder get() = importFolder ?: autoFolder

    var found by mutableStateOf<Found?>(null)
        private set

    fun watchImports(tree: Uri) {
        val resolver = context.contentResolver
        importFolder?.takeIf { it != tree && it != autoFolder }?.let { old -> runCatching { resolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        importFolder = tree
        prefs.edit { putString(IMPORT_FOLDER, tree.toString()) }
        lookForImport()
    }

    fun lookForImport() {
        val tree = watchedFolder ?: return
        scope.launch {
            found =
                withContext(Dispatchers.IO) { runCatching { listed(tree) }.onFailure { Log.w(TAG, "can't list $tree", it) }.getOrDefault(emptyList()) }
                    .let { newestToImport(it, prefs.getString(IMPORTED, null)) }
        }
    }

    fun importFound(f: Found) {
        prefs.edit { putString(IMPORTED, importedKey(f)) }
        found = null
        import(Uri.parse(f.uri))
    }

    @WorkerThread
    private fun listed(tree: Uri): List<Found> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE)
        val out = ArrayList<Found>()
        context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) out += Found(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString(), c.getString(1), c.getLong(2), c.getLong(3))
        }
        return out
    }

    fun autoTo(tree: Uri?) {
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        autoFolder?.takeIf { it != tree }?.let { old -> runCatching { resolver.releasePersistableUriPermission(old, flags) } }
        tree?.let { resolver.takePersistableUriPermission(it, flags) }
        autoFolder = tree
        autoFailed = null
        prefs.edit {
            putString(AUTO_FOLDER, tree?.toString())
            remove(AUTO_LAST)
        }
        lastAuto = null
        backUpIfDue()
    }

    fun backUpIfDue(today: LocalDate = LocalDate.now()) {
        val tree = autoFolder ?: return
        if (busy || lastAuto == today) return
        autoRunning = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { autoBackUp(tree, today) }
                lastAuto = today
                autoFailed = null
                prefs.edit { putString(AUTO_LAST, today.toString()) }
            } catch (e: Exception) {
                Log.w(TAG, "daily backup failed", e)
                autoFailed = e.message ?: e.toString()
            } finally {
                autoRunning = false
            }
        }
    }

    @WorkerThread
    private fun autoBackUp(
        tree: Uri,
        today: LocalDate,
    ) {
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val existing = children(tree)
        existing[autoName(today)]?.let { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it)) }
        val file = DocumentsContract.createDocument(resolver, root, "application/gzip", autoName(today)) ?: error("can't create a file in $tree")
        (resolver.openOutputStream(file, "wt") ?: error("can't write $file")).use { backup.export(it) }
        val after = children(tree)
        for (name in stale(after.keys, AUTO_KEEP)) {
            after[name]?.let { runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it)) } }
        }
    }

    @WorkerThread
    private fun children(tree: Uri): Map<String, String> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val out = HashMap<String, String>()
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) out[c.getString(1)] = c.getString(0)
        }
        return out
    }

    private val backup get() = Backup(LauncherData.guestDataDirs(context), Proot.GUEST_HOME.removePrefix("/"))

    val dataCommand get() = Backup.dataCommand(SHARED_DATA, LauncherData.guestDataDirs(context).map { it.first }) + " && omalauncher share $SHARED_DATA"

    val linuxCommand get() = Backup.linuxCommand(SHARED_LINUX) + "; omalauncher share $SHARED_LINUX"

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
                restore(archive)
            } finally {
                archive.delete()
            }
        }

    fun importCopied(archive: File) =
        job(BackupState.Importing) {
            try {
                restore(archive)
            } finally {
                archive.delete()
            }
        }

    private suspend fun restore(archive: File): BackupState {
        val imported = backup.import(archive, File(context.filesDir, "import-staging"))
        if (imported.dirs.isEmpty() && !imported.linux) return BackupState.NotABackup
        val linux =
            when {
                !imported.linux -> LinuxImport.None
                bootstrap.useTarball(archive) -> LinuxImport.Installing
                else -> LinuxImport.AlreadySetUp
            }
        if (linux == LinuxImport.Installing) withContext(Dispatchers.Main) { installLinux() }
        return BackupState.Imported(imported.files, linux)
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
        private const val AUTO_FOLDER = "auto_folder"
        private const val AUTO_LAST = "auto_last"
        private const val IMPORT_FOLDER = "import_folder"
        private const val IMPORTED = "imported"
        const val AUTO_KEEP = 7
        private val AUTO = Regex("""omalauncher-auto-(\d{4}-\d{2}-\d{2})\.tar\.gz""")

        fun autoName(day: LocalDate) = "omalauncher-auto-$day.tar.gz"

        fun stale(
            names: Collection<String>,
            keep: Int,
        ): List<String> = names.filter(AUTO::matches).sortedDescending().drop(keep)

        const val SHARED_DATA = "/tmp/omalauncher-backup.tar.gz"
        const val SHARED_LINUX = "/tmp/omalauncher-linux.tar.gz"

        fun importedKey(f: Found) = "${f.name}@${f.modified}"

        fun newestToImport(
            files: List<Found>,
            imported: String?,
        ): Found? = files.filter { looksLikeBackup(it.name) && !AUTO.matches(it.name) && it.size > 0 }.maxByOrNull { it.modified }?.takeIf { importedKey(it) != imported }

        fun looksLikeBackup(name: String) = name.startsWith("omalauncher") && (name.endsWith(".tar.gz") || name.endsWith(".tgz"))
    }
}
