package dev.omalauncher.storage

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class Backup(
    private val dirs: List<Pair<String, File>>,
    private val guestHome: String = "root",
) {
    data class Imported(
        val files: Int,
        val dirs: List<String>,
        val linux: Boolean,
    )

    fun export(out: OutputStream) {
        TarArchiveOutputStream(GZIPOutputStream(BufferedOutputStream(out, 1 shl 16))).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            for ((path, dir) in dirs) {
                if (!dir.isDirectory) continue
                val root = dir.toPath()
                Files.walkFileTree(
                    root,
                    object : SimpleFileVisitor<Path>() {
                        override fun preVisitDirectory(
                            d: Path,
                            attrs: BasicFileAttributes,
                        ): FileVisitResult {
                            tar.putArchiveEntry(TarArchiveEntry(nameOf(path, root, d) + "/"))
                            tar.closeArchiveEntry()
                            return FileVisitResult.CONTINUE
                        }

                        override fun visitFile(
                            file: Path,
                            attrs: BasicFileAttributes,
                        ): FileVisitResult {
                            val name = nameOf(path, root, file)
                            when {
                                attrs.isSymbolicLink -> {
                                    val entry = TarArchiveEntry(name, TarConstants.LF_SYMLINK)
                                    entry.linkName = Files.readSymbolicLink(file).toString()
                                    tar.putArchiveEntry(entry)
                                    tar.closeArchiveEntry()
                                }
                                attrs.isRegularFile -> {
                                    val entry = TarArchiveEntry(file.toFile(), name)
                                    tar.putArchiveEntry(entry)
                                    Files.newInputStream(file).use { it.copyTo(tar) }
                                    tar.closeArchiveEntry()
                                }
                            }
                            return FileVisitResult.CONTINUE
                        }

                        override fun visitFileFailed(
                            file: Path,
                            exc: IOException,
                        ) = FileVisitResult.CONTINUE
                    },
                )
            }
        }
    }

    fun import(
        archive: File,
        staging: File,
    ): Imported {
        LauncherData.deleteTree(staging)
        staging.mkdirs()
        var files = 0
        var linux = false
        val touched = sortedSetOf<Int>()
        TarArchiveInputStream(GZIPInputStream(BufferedInputStream(archive.inputStream(), 1 shl 16), 1 shl 16)).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val name = entry.name.removePrefix("./").trimEnd('/')
                if (name == "etc/os-release" || name == "usr/lib/os-release") linux = true
                val inHome = name.removePrefix("$guestHome/")
                val at = dirs.indexOfFirst { (path, _) -> inHome == path || inHome.startsWith("$path/") }
                if (at < 0) continue
                val sub = inHome.removePrefix(dirs[at].first).removePrefix("/")
                if (sub.split('/').any { it == ".." }) continue
                touched += at
                val target = if (sub.isEmpty()) File(staging, "$at") else File(File(staging, "$at"), sub)
                when {
                    entry.isDirectory -> target.mkdirs()
                    entry.isSymbolicLink -> {
                        target.parentFile?.mkdirs()
                        target.delete()
                        Files.createSymbolicLink(target.toPath(), Paths.get(entry.linkName))
                    }
                    entry.isFile -> {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { tar.copyTo(it) }
                        files++
                    }
                }
            }
        }
        for (at in touched) {
            val from = File(staging, "$at")
            val to = dirs[at].second
            LauncherData.deleteTree(to)
            to.parentFile?.mkdirs()
            if (!from.renameTo(to)) {
                from.copyRecursively(to, overwrite = true)
                LauncherData.deleteTree(from)
            }
        }
        LauncherData.deleteTree(staging)
        return Imported(files, touched.map { dirs[it].first }, linux)
    }

    private fun nameOf(
        path: String,
        root: Path,
        p: Path,
    ): String {
        val rel = root.relativize(p).toString().replace(File.separatorChar, '/')
        return if (rel.isEmpty()) path else "$path/$rel"
    }

    companion object {
        val LINUX_EXCLUDES = listOf("proc", "sys", "dev", "tmp", "run", "sdcard", "storage", "var/lib/proot", "var/cache/pacman/pkg")

        fun linuxCommand(out: String) =
            "tar -czpf $out -C / " + LINUX_EXCLUDES.joinToString(" ") { "--exclude=./$it" } + " --warning=no-file-ignored --ignore-failed-read ."

        fun dataCommand(
            out: String,
            dirs: List<String>,
        ) = "cd ~ && tar --ignore-failed-read -czf $out " + dirs.joinToString(" ")
    }
}
