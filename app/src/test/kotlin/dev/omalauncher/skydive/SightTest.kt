package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.random.Random

class SightTest {
    private val words =
        mapOf(
            "PLAY" to listOf("11110100000111010001", "10001100001000110001", "11110100001000101010", "10000100001111100100", "10000111101000100100"),
            "SHOP" to listOf("01111100010111011110", "10000100011000110001", "01110111111000111110", "00001100011000110000", "11110100010111010000"),
            "SKIP" to listOf("01111100010111011110", "10000100100010010001", "01110111000010011110", "00001100100010010000", "11110100010111010000"),
        )

    internal fun screen(
        buttons: List<Triple<String, Float, Float>>,
        seed: Int = 1,
        width: Int = 640,
        height: Int = 296,
        color: Int = 0x2060d0,
        light: Int = 0,
    ): Pixels {
        val r = Random(seed)
        val out = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val v = (18 * sin(x / 60f + seed) + 14 * sin(y / 45f + seed * 2)).toInt()
                out[y * width + x] = ((60 + v) shl 16) or ((90 + v) shl 8) or (80 + v)
            }
        }
        val short = minOf(width, height)
        val cell = short / 148f
        for ((word, bx, by) in buttons) {
            val w = short * 0.3f
            val h = short * 0.12f
            for (y in (by * height - h / 2).toInt()..(by * height + h / 2).toInt()) {
                for (x in (bx * width - w / 2).toInt()..(bx * width + w / 2).toInt()) {
                    if (x !in 0 until width || y !in 0 until height) continue
                    val c = ((x - bx * width) / (cell * 1.6f) + 10).toInt()
                    val l = ((y - by * height) / (cell * 2) + 2.5f).toInt()
                    out[y * width + x] = if (c in 0..19 && l in 0..4 && words.getValue(word)[l][c] == '1') 0xffffff else color
                }
            }
        }
        for (i in out.indices) {
            val n = r.nextInt(-8, 9) + light
            val c = out[i]
            out[i] = (0xff shl 24) or (((c shr 16 and 0xff) + n).coerceIn(0, 255) shl 16) or (((c shr 8 and 0xff) + n).coerceIn(0, 255) shl 8) or ((c and 0xff) + n).coerceIn(0, 255)
        }
        return Pixels(width, height, out)
    }

    @Test fun aButtonIsFoundWhereItWasOverAMovingBackground() {
        val look = Sight.look(screen(listOf(Triple("PLAY", 0.5f, 0.85f))), 0.5f, 0.85f)!!
        for (seed in 2..12) {
            val found = Sight.find(screen(listOf(Triple("PLAY", 0.5f, 0.85f)), seed, light = seed - 7), look, 0.5f, 0.85f, everywhere = false)
            assertNotNull("seed $seed", found)
            assertEquals(0.5f, found!!.x, 0.02f)
            assertEquals(0.85f, found.y, 0.03f)
        }
    }

    @Test fun itIsFoundAfterItMovedAndAtAnotherSize() {
        val look = Sight.look(screen(listOf(Triple("PLAY", 0.5f, 0.85f)), width = 1280, height = 592), 0.5f, 0.85f)!!
        val found = Sight.find(screen(listOf(Triple("PLAY", 0.25f, 0.4f), Triple("SHOP", 0.7f, 0.85f)), seed = 5), look, 0.5f, 0.85f)
        assertNotNull(found)
        assertEquals(0.25f, found!!.x, 0.02f)
        assertEquals(0.4f, found.y, 0.03f)
    }

    @Test fun anotherButtonInItsPlaceIsNotIt() {
        val look = Sight.look(screen(listOf(Triple("PLAY", 0.5f, 0.85f))), 0.5f, 0.85f)!!
        for (seed in 2..12) {
            for (other in listOf("SHOP", "SKIP")) assertNull("$other $seed", Sight.find(screen(listOf(Triple(other, 0.5f, 0.85f)), seed), look, 0.5f, 0.85f))
            assertNull("greyed out $seed", Sight.find(screen(listOf(Triple("PLAY", 0.5f, 0.85f)), seed, color = 0x606060), look, 0.5f, 0.85f))
            assertNull("gone $seed", Sight.find(screen(emptyList(), seed), look, 0.5f, 0.85f))
        }
    }

    @Test fun aBlankPlaceIsNothingToRecognize() {
        assertNull(Sight.look(Pixels(300, 600, IntArray(180_000) { 0xff202020.toInt() }), 0.5f, 0.5f))
        assertNull(Sight.find(screen(emptyList()), "not a picture", 0.5f, 0.5f))
    }

    @Test fun lookingEverywhereIsQuick() {
        val look = Sight.look(screen(listOf(Triple("PLAY", 0.5f, 0.85f))), 0.5f, 0.85f)!!
        val other = screen(emptyList(), 3)
        repeat(5) { Sight.find(other, look, 0.5f, 0.85f) }
        val began = System.nanoTime()
        repeat(5) { Sight.find(other, look, 0.5f, 0.85f) }
        val each = (System.nanoTime() - began) / 5_000_000
        assertTrue("$each ms", each < 400)
    }
}
