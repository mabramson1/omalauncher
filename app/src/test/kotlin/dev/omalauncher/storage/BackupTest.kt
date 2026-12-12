package dev.omalauncher.storage

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.GZIPOutputStream

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun dirs(root: File) =
        listOf(
            ".config/omalauncher/widgets" to File(root, "widgets"),
            ".config/omalauncher/home" to File(root, "home"),
            ".config/omarchy/themes" to File(root, "themes"),
        )

    private fun archive(
        file: File,
        entries: List<Pair<String, String?>>,
    ) = file.also {
        TarArchiveOutputStream(GZIPOutputStream(it.outputStream())).use { tar ->
            for ((name, text) in entries) {
                val bytes = text?.toByteArray()
                val entry = TarArchiveEntry(if (bytes == null) "$name/" else name)
                if (bytes != null) entry.size = bytes.size.toLong()
                tar.putArchiveEntry(entry)
                bytes?.let(tar::write)
                tar.closeArchiveEntry()
            }
        }
    }

    @Test fun importsWhatItExports() {
        val from = tmp.newFolder("from")
        File(from, "widgets/clock.owl").apply { parentFile.mkdirs() }.writeText("widget")
        File(from, "home/layout.toml").apply { parentFile.mkdirs() }.writeText("version = 1")
        File(from, "themes/mine/colors.toml").apply { parentFile.mkdirs() }.writeText("accent = 1")
        val file = tmp.newFile("backup.tar.gz")
        file.outputStream().use { Backup(dirs(from)).export(it) }

        val to = tmp.newFolder("to")
        File(to, "widgets/old.owl").apply { parentFile.mkdirs() }.writeText("old")
        val imported = Backup(dirs(to)).import(file, File(to, "staging"))

        assertEquals(3, imported.files)
        assertFalse(imported.linux)
        assertEquals("widget", File(to, "widgets/clock.owl").readText())
        assertFalse(File(to, "widgets/old.owl").exists())
        assertEquals("version = 1", File(to, "home/layout.toml").readText())
        assertEquals("accent = 1", File(to, "themes/mine/colors.toml").readText())
        assertFalse(File(to, "staging").exists())
    }

    @Test fun readsTheTerminalCommandsArchives() {
        val data =
            archive(
                tmp.newFile("data.tar.gz"),
                listOf(".config/omalauncher/home" to null, ".config/omalauncher/home/layout.toml" to "a"),
            )
        val to = tmp.newFolder("to")
        File(to, "widgets/keep.owl").apply { parentFile.mkdirs() }.writeText("keep")
        val imported = Backup(dirs(to)).import(data, File(to, "staging"))
        assertEquals(listOf(".config/omalauncher/home"), imported.dirs)
        assertEquals("a", File(to, "home/layout.toml").readText())
        assertTrue("a directory the archive doesn't have stays", File(to, "widgets/keep.owl").exists())

        val linux =
            archive(
                tmp.newFile("linux.tar.gz"),
                listOf("./etc/os-release" to "ID=archarm", "./usr/bin/ls" to "elf", "./root/.config/omalauncher/widgets/w.owl" to "w"),
            )
        val withLinux = Backup(dirs(to)).import(linux, File(to, "staging"))
        assertTrue(withLinux.linux)
        assertEquals(1, withLinux.files)
        assertEquals("w", File(to, "widgets/w.owl").readText())
    }

    @Test fun staysInsideItsDirectories() {
        val bad = archive(tmp.newFile("bad.tar.gz"), listOf(".config/omalauncher/home/../../../escaped" to "x", "etc/passwd" to "x"))
        val to = tmp.newFolder("to")
        val imported = Backup(dirs(to)).import(bad, File(to, "staging"))
        assertEquals(0, imported.files)
        assertFalse(File(tmp.root, "escaped").exists())
        assertFalse(File(to, "escaped").exists())
    }

    @Test fun theTerminalCommandsNameEveryDirectory() {
        val command = Backup.dataCommand("/sdcard/Download/b.tar.gz", dirs(tmp.root).map { it.first })
        for ((path, _) in dirs(tmp.root)) assertTrue(command, " $path" in command)
        val linux = Backup.linuxCommand("/sdcard/Download/l.tar.gz")
        for (skip in listOf("proc", "sys", "dev", "sdcard", "var/lib/proot")) assertTrue(linux, "--exclude=./$skip " in linux)
    }

    @Test fun dailyBackupsKeepTheNewestAndLeaveOtherFilesAlone() {
        val days = (1..10).map { LauncherBackups.autoName(java.time.LocalDate.of(2026, 12, it)) }
        val names = days.shuffled() + listOf("omalauncher-backup.tar.gz", "notes.txt", "omalauncher-auto-junk.tar.gz")
        assertEquals(days.take(3).sortedDescending(), LauncherBackups.stale(names, 7))
        assertEquals("omalauncher-auto-2026-12-06.tar.gz", LauncherBackups.autoName(java.time.LocalDate.of(2026, 12, 6)))
    }

    @Test fun aSharedBackupIsKnownByItsName() {
        for (n in listOf("omalauncher-backup.tar.gz", "omalauncher-linux.tar.gz", "omalauncher-auto-2026-12-12.tar.gz", "omalauncher.tgz")) assertTrue(n, LauncherBackups.looksLikeBackup(n))
        for (n in listOf("paper.pdf", "photos.tar.gz", "omalauncher.txt")) assertTrue(n, !LauncherBackups.looksLikeBackup(n))
    }

    @Test fun bringsOverTheNewestExportOnce() {
        fun f(
            name: String,
            modified: Long,
            size: Long = 10,
        ) = LauncherBackups.Found("content://x/$name", name, modified, size)
        val export = f("omalauncher-linux.tar.gz", 300)
        val files = listOf(f("omalauncher-backup.tar.gz", 100), export, f("omalauncher-auto-2026-12-12.tar.gz", 900), f("photos.tar.gz", 950), f("omalauncher-empty.tar.gz", 999, 0))
        assertEquals(export, LauncherBackups.newestToImport(files, null))
        assertEquals(null, LauncherBackups.newestToImport(files, LauncherBackups.importedKey(export)))
        assertEquals(export, LauncherBackups.newestToImport(files, LauncherBackups.importedKey(f("omalauncher-linux.tar.gz", 200))))
    }
}
