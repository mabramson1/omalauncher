package dev.omalauncher.reading

import dev.omalauncher.HostNative
import dev.omalauncher.linux.Pixels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File

class PictureReaderTest {
    private fun picture(
        width: Int,
        height: Int,
        vararg labels: Triple<String, Int, Int>,
    ): Pixels {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(30, 90, 70)
        g.fillRect(0, 0, width, height)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 40)
        for ((text, x, y) in labels) {
            g.color = Color(0, 120, 220)
            g.fillRoundRect(x - 40, y - 70, g.fontMetrics.stringWidth(text) + 80, 110, 24, 24)
            g.color = Color.WHITE
            g.drawString(text, x, y)
        }
        return Pixels(width, height, image.getRGB(0, 0, width, height, null, 0, width))
    }

    private val work = CoroutineScope(Dispatchers.Default)

    private val reader = PictureReader({ File("src/foss/assets/reading/$it").readBytes() }, work, { true })

    @Test fun aGamesButtonsAreReadWhereTheyAre() {
        val words = reader.read(picture(720, 1560, Triple("Play Hand", 80, 1300), Triple("Discard", 440, 1300), Triple("Score at least 300", 100, 200)))
        assertEquals(listOf("Score at least 300", "Play Hand", "Discard"), words.map { it.text })
        val play = words[1]
        assertEquals(true, (play.left + play.right) / 2 in 140..220 && (play.top + play.bottom) / 2 in 1265..1305)
    }

    @Test fun anEmptyPictureSaysNothing() = assertEquals(0, reader.read(picture(720, 1560)).size)

    @Test fun aPhoneTooSlowToReadIsNotHeldUp() =
        runBlocking<Unit> {
            val slow =
                PictureReader(
                    {
                        Thread.sleep(500)
                        File("src/foss/assets/reading/$it").readBytes()
                    },
                    work,
                    { true },
                    patienceMs = 50,
                )
            val p = picture(320, 320, Triple("Play", 80, 160))
            val began = System.nanoTime()
            assertEquals(0, slow.words(p).size)
            assertEquals(0, slow.words(p).size)
            assertTrue((System.nanoTime() - began) / 1_000_000 < 400)
            withTimeout(20_000) { while (slow.words(p).isEmpty()) delay(50) }
        }

    @Test fun aBrokenModelIsNoCrash() {
        assertNull(Onnx.open(ByteArray(100) { it.toByte() }, 1))
        assertEquals(0, PictureReader({ ByteArray(100) }, work, { true }).read(picture(320, 320)).size)
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun library() {
            val runtime = System.getenv("ONNXRUNTIME_LIB")
            assumeTrue("ONNXRUNTIME_LIB names no onnxruntime library for this machine", runtime != null && File(runtime).isFile)
            HostNative.load("onnx.c", extra = listOf("-ldl"))
            assumeTrue(OnnxNative.start(runtime!!))
        }
    }
}
