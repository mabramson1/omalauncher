package dev.omalauncher.skydive

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EarlyTest {
    private fun b(n: Int) = byteArrayOf(n.toByte())

    @Test fun whatWasSaidBeforeItWasReadyComesFirst() {
        val early = Early()
        assertEquals(0, early.through(b(1), false).size)
        assertEquals(0, early.through(b(2), false).size)
        assertEquals(listOf(1, 2, 3), early.through(b(3), true).map { it[0].toInt() })
        assertEquals(listOf(4), early.through(b(4), true).map { it[0].toInt() })
    }

    @Test fun onlyTheLastSecondsAreKept() {
        val early = Early()
        repeat(100) { early.through(ByteArray(16_000), false) }
        assertEquals(25, early.through(ByteArray(16_000), true).size)
    }

    @Test fun samplesBecomeSoundGeminiReads() {
        val pieces = Early.pieces(FloatArray(700) { if (it == 0) 1f else if (it == 1) -1f else 0f })
        assertEquals(listOf(1280, 120), pieces.map { it.size })
        assertArrayEquals(byteArrayOf(-1, 127, 1, -128, 0, 0), pieces[0].copyOf(6))
    }
}
