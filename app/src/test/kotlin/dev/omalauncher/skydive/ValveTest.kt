package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class ValveTest {
    private val valve = Valve(16_000)

    private fun sound(level: Int) =
        ByteArray(640).also { b ->
            for (i in 0 until 320) {
                val v = (sin(i * 0.4) * level).toInt()
                b[2 * i] = v.toByte()
                b[2 * i + 1] = (v shr 8).toByte()
            }
        }

    private fun quiet(seconds: Int) = (1..seconds * 50).map { valve.through(sound(40), false) }

    @Test fun silenceStopsBeingSentAfterAWhile() {
        val out = quiet(10)
        assertTrue(out.take(150).all { it.pieces.size == 1 })
        assertEquals(1, out.count { it.closes })
        assertTrue(out.drop(210).all { it.pieces.isEmpty() })
        assertFalse(valve.open)
    }

    @Test fun whatWasSaidJustBeforeItOpenedComesAlong() {
        quiet(10)
        val out = valve.through(sound(40), true)
        assertTrue("${out.pieces.size}", out.pieces.size in 45..55)
        assertTrue(valve.open)
    }

    @Test fun aLoudSoundOpensItEvenIfNobodySaysItsSpeech() {
        quiet(10)
        assertTrue(valve.through(sound(4_000), false).pieces.size > 1)
    }

    @Test fun withoutADetectorEverythingIsSent() {
        assertTrue((1..1_000).all { valve.through(sound(10), null).pieces.size == 1 })
    }
}
