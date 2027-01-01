package dev.omalauncher.speed

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class Compiled {
    Running,
    NextStart,
    Not,
    ;

    companion object {
        fun of(
            runs: Boolean,
            filter: String?,
        ): Compiled =
            when {
                runs -> Running
                filter != null && (filter.startsWith("speed") || filter.startsWith("everything")) -> NextStart
                else -> Not
            }
    }
}

internal object OatFile {
    private const val KEY = "compiler-filter\u0000"
    private val ISAS = mapOf("arm64-v8a" to "arm64", "armeabi-v7a" to "arm", "armeabi" to "arm")
    private val kinds = listOf(".odex", ".oat", "@classes.dex")

    fun runs(
        maps: Sequence<String>,
        app: String,
    ): Boolean =
        maps.any { line ->
            val file = line.substringAfter('/', "")
            line.substringAfter(' ').take(4).contains('x') && ("/$app-" in file || "@$app-" in file) && kinds.any(file::endsWith)
        }

    fun folders(abis: List<String>): List<String> = abis.map { ISAS[it] ?: it }.distinct()

    fun filter(head: ByteArray): String? {
        val text = String(head, Charsets.ISO_8859_1)
        val from = text.indexOf(KEY).takeIf { it >= 0 } ?: return null
        val end = text.indexOf('\u0000', from + KEY.length).takeIf { it >= 0 } ?: return null
        return text.substring(from + KEY.length, end)
    }
}

internal fun isProfile(bytes: ByteArray): Boolean = bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "pro\u0000"

internal fun dexMetadata(profile: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        zip.putNextEntry(
            ZipEntry("primary.prof").apply {
                method = ZipEntry.STORED
                size = profile.size.toLong()
                compressedSize = size
                crc = CRC32().apply { update(profile) }.value
            },
        )
        zip.write(profile)
        zip.closeEntry()
    }
    return out.toByteArray()
}

internal fun compilesByItself(
    wanted: Boolean,
    now: Compiled,
    version: Int,
    tried: Int,
): Boolean = wanted && now != Compiled.Running && version != tried
