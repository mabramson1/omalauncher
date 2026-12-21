package dev.omalauncher.llm

import androidx.annotation.WorkerThread
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class ModelFile(
    val path: String,
    val size: Long,
    val sha256: String,
)

data class LocalModelSpec(
    val id: String,
    val name: String,
    val repo: String,
    val revision: String,
    val license: String,
    val files: List<ModelFile>,
) {
    val bytes: Long get() = files.sumOf { it.size }

    fun url(file: ModelFile): String = "https://huggingface.co/$repo/resolve/$revision/${file.path}"
}

object LocalModels {
    const val ASSET = "local-models.json"

    fun parse(json: String): List<LocalModelSpec> {
        val models = JSONObject(json).getJSONArray("models")
        return (0 until models.length()).map { i ->
            val m = models.getJSONObject(i)
            val files = m.getJSONArray("files")
            LocalModelSpec(
                id = m.getString("id"),
                name = m.getString("name"),
                repo = m.getString("repo"),
                revision = m.getString("revision"),
                license = m.getString("license"),
                files =
                    (0 until files.length()).map { j ->
                        val f = files.getJSONObject(j)
                        ModelFile(f.getString("path"), f.getLong("size"), f.getString("sha256").lowercase())
                    },
            )
        }
    }

    fun missing(
        dir: File,
        spec: LocalModelSpec,
    ): List<ModelFile> = spec.files.filter { File(dir, it.path).let { f -> !f.isFile || f.length() != it.size } }

    fun downloadedBytes(
        dir: File,
        spec: LocalModelSpec,
    ): Long = spec.files.sumOf { f -> File(dir, f.path).takeIf { it.isFile }?.length()?.coerceAtMost(f.size) ?: 0L }

    @WorkerThread
    fun damaged(
        dir: File,
        spec: LocalModelSpec,
        progress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): List<ModelFile> {
        val total = spec.bytes
        var done = 0L
        return spec.files.filter { f ->
            val file = File(dir, f.path)
            val ok = file.isFile && file.length() == f.size && sha256(file) { n -> progress(done + n, total) } == f.sha256
            done += f.size
            progress(done, total)
            !ok
        }
    }

    @WorkerThread
    fun sha256(
        file: File,
        progress: (Long) -> Unit = {},
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 20)
        var read = 0L
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                read += n
                if (read and ((64L shl 20) - 1) < n) progress(read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
