package dev.omalauncher.page

import java.io.File

internal class SavedLook(
    val jpeg: ByteArray,
    val at: Long,
)

internal class LookFiles(
    private val dir: File,
    private val most: Int = 12,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Synchronized
    fun keep(
        app: String,
        jpeg: ByteArray,
    ) {
        dir.mkdirs()
        val part = File(dir, "$app.part")
        part.writeBytes(jpeg)
        val file = fileOf(app)
        if (!part.renameTo(file)) return
        file.setLastModified(now())
        dir.listFiles { f -> f.name.endsWith(SUFFIX) }.orEmpty().sortedByDescending(File::lastModified).drop(most).forEach(File::delete)
    }

    @Synchronized
    fun of(app: String): SavedLook? = fileOf(app).takeIf(File::isFile)?.let { SavedLook(it.readBytes(), it.lastModified()) }

    private fun fileOf(app: String) = File(dir, app + SUFFIX)

    private companion object {
        const val SUFFIX = ".jpg"
    }
}

internal fun allOneColor(pixels: IntArray): Boolean = pixels.distinct().size <= 1

internal class LookPace {
    private var due = false
    private var last: Long? = null

    fun drawn(at: Long): Long? {
        if (due) return null
        due = true
        return if (last.let { it != null && at - it < APART_MS }) APART_MS else SETTLES_MS
    }

    fun taken(at: Long) {
        due = false
        last = at
    }

    fun again() {
        due = false
        last = null
    }

    private companion object {
        const val SETTLES_MS = 1_500L
        const val APART_MS = 20_000L
    }
}
