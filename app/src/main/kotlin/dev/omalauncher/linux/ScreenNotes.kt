package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Str
import java.io.File

class ScreenNotes(
    private val dir: File,
) {
    @Synchronized
    fun apps(): List<String> = dir.listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith(".") }?.map { it.name.removeSuffix(".json") }?.sorted().orEmpty()

    @Synchronized
    fun of(pkg: String): List<String> {
        val file = fileOf(pkg) ?: return emptyList()
        if (!file.isFile) return emptyList()
        return (runCatching { Json.parse(file.readText()) }.getOrNull() as? Lst)?.items?.mapNotNull { (it as? Str)?.v }.orEmpty()
    }

    @Synchronized
    fun add(
        pkg: String,
        note: String,
    ): List<String>? {
        val text = note.trim().take(MAX_LENGTH).takeIf { it.isNotEmpty() } ?: return null
        val notes = (of(pkg).filterNot { it == text } + text).takeLast(MAX_NOTES)
        return notes.takeIf { write(pkg, it) }
    }

    @Synchronized
    fun remove(
        pkg: String,
        number: Int,
    ): List<String>? {
        val notes = of(pkg)
        if (number !in 1..notes.size) return null
        val left = notes.filterIndexed { i, _ -> i != number - 1 }
        return left.takeIf { write(pkg, it) }
    }

    private fun write(
        pkg: String,
        notes: List<String>,
    ): Boolean {
        val file = fileOf(pkg) ?: return false
        if (notes.isEmpty()) return file.delete() || !file.exists()
        dir.mkdirs()
        val json = Json.write(Lst(notes.map(::Str))) ?: return false
        val tmp = File(dir, ".${file.name}.tmp")
        tmp.writeText(json)
        return tmp.renameTo(file)
    }

    private fun fileOf(pkg: String): File? = pkg.takeIf { PACKAGE.matches(it) }?.let { File(dir, "$it.json") }

    private companion object {
        val PACKAGE = Regex("[A-Za-z0-9_.]{1,200}")
        const val MAX_NOTES = 20
        const val MAX_LENGTH = 300
    }
}
