package dev.omalauncher.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalModelsTest {
    private val catalog = LocalModels.parse(File("src/main/assets/${LocalModels.ASSET}").readText())

    @Test fun catalogListsTheModelsWithTheirFiles() {
        assertEquals(listOf("lfm3-1.7b", "minicpm5-2b", "minicpm5-15b"), catalog.map { it.id })
        for (m in catalog) {
            val paths = m.files.map { it.path }
            for (needed in listOf("config.json", "tokenizer.json", "tokenizer_config.json", "chat_template.jinja")) assertTrue("${m.id} lacks $needed", needed in paths)
            assertTrue(m.files.any { it.path.endsWith(".safetensors") })
            assertTrue(m.files.all { it.sha256.matches(Regex("[0-9a-f]{64}")) && it.size > 0 })
            assertTrue(m.url(m.files[0]).startsWith("https://huggingface.co/${m.repo}/resolve/${m.revision}/"))
        }
    }

    @Test fun findsMissingAndDamagedFiles() {
        val dir = Files.createTempDirectory("model").toFile()
        val good = "{}".toByteArray()
        val spec =
            LocalModelSpec(
                "t", "T", "o/r", "rev", "MIT",
                listOf(ModelFile("config.json", good.size.toLong(), "44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a"), ModelFile("w/model.safetensors", 3, "0".repeat(64))),
            )
        assertEquals(2, LocalModels.missing(dir, spec).size)
        File(dir, "config.json").writeBytes(good)
        File(dir, "w").mkdirs()
        File(dir, "w/model.safetensors").writeBytes(byteArrayOf(1, 2))
        assertEquals(listOf("w/model.safetensors"), LocalModels.missing(dir, spec).map { it.path })
        assertEquals(4L, LocalModels.downloadedBytes(dir, spec))
        File(dir, "w/model.safetensors").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(emptyList<ModelFile>(), LocalModels.missing(dir, spec))
        assertEquals(listOf("w/model.safetensors"), LocalModels.damaged(dir, spec).map { it.path })
        dir.deleteRecursively()
    }
}
