package dev.omalauncher.linux

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import java.io.File

class ScreenTasks(
    private val dir: File,
) {
    var changes by mutableIntStateOf(0)
        private set

    @Synchronized
    fun names(): List<String> =
        dir.listFiles { f -> f.name.endsWith(SUFFIX) }?.map { it.name.removeSuffix(SUFFIX) }?.sortedBy { it.lowercase() }.orEmpty()

    @Synchronized
    fun steps(name: String): List<List<String>>? {
        val file = fileOf(name) ?: return null
        if (!file.isFile) return null
        val root = runCatching { Json.parse(file.readText()) }.getOrNull() as? Obj ?: return null
        return (root.fields["steps"] as? Lst)?.items?.map { step -> (step as? Lst)?.items?.mapNotNull { (it as? Str)?.v } ?: return null }
    }

    @Synchronized
    fun save(
        name: String,
        steps: List<List<String>>,
    ): Boolean {
        val file = fileOf(name) ?: return false
        dir.mkdirs()
        val json = Json.write(Obj(mapOf("steps" to Lst(steps.map { step -> Lst(step.map(::Str)) })))) ?: return false
        val tmp = File(dir, ".${file.name}.tmp")
        tmp.writeText(json)
        return tmp.renameTo(file).also { if (it) changes++ }
    }

    @Synchronized
    fun forget(name: String): Boolean = (fileOf(name)?.delete() == true).also { if (it) changes++ }

    private fun fileOf(name: String): File? = name.trim().takeIf(::valid)?.let { File(dir, it + SUFFIX) }

    companion object {
        private const val SUFFIX = ".json"
        private val NAME = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} _-]{0,39}")

        fun valid(name: String) = NAME.matches(name.trim())
    }
}
