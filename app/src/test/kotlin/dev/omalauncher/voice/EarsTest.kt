package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EarsTest {
    private fun sound(level: Float) = FloatArray(512) { if (it % 2 == 0) level else -level }

    @Test fun aShortPauseIsNoticedOnce() {
        val dip = Ears.Dip()
        repeat(10) { assertFalse(dip.add(sound(0.1f)).quiet) }
        val now = List(8) { dip.add(sound(0.004f)) }
        assertEquals(listOf(3), now.indices.filter { now[it].just })
        assertEquals(listOf(3, 4, 5, 6, 7), now.indices.filter { now[it].quiet })
        assertFalse("speech again", dip.add(sound(0.08f)).quiet)
    }

    @Test fun aConsonantIsNoPause() {
        val dip = Ears.Dip()
        repeat(10) { dip.add(sound(0.1f)) }
        repeat(3) { assertFalse(dip.add(sound(0.002f)).quiet) }
        assertFalse(dip.add(sound(0.1f)).quiet)
    }

    @Test fun theSameWordsArentHeardTwice() {
        assertTrue(Ears.sameWords("Go back", "go back."))
        assertFalse(Ears.sameWords("Go back", "Go back to the list"))
    }
}
