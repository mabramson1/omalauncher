package dev.omalauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionTest {
    @Test fun androidDecidesUnlessARateWasPicked() {
        assertEquals(Rate.Free, rateFor("auto", saver = false))
        assertEquals(Rate.High, rateFor("max", saver = false))
        assertEquals(Rate.Sixty, rateFor("60", saver = false))
    }

    @Test fun batterySaverOnlyEverSlowsItDown() {
        assertEquals(Rate.Free, rateFor("max", saver = true))
        assertEquals(Rate.Sixty, rateFor("60", saver = true))
    }

    @Test fun animationsRunOnTopOfAndroidsOwnScale() {
        assertEquals(1f, motionScale(1f, "normal"), 0f)
        assertEquals(0.5f, motionScale(0.5f, "normal"), 0f)
        assertEquals(0f, motionScale(1f, "off"), 0f)
        assertEquals(0f, motionScale(0f, "slow"), 0f)
        assertEquals(0.3f, motionScale(0.5f, "fast"), 0.001f)
        assertEquals(1.6f, motionScale(1f, "slow"), 0.001f)
    }

    @Test fun theSixtyHertzModeIsTheOneOfTheSameSize() {
        val modes = listOf(Mode(1, 1440, 3120, 120f), Mode(2, 1080, 2340, 60f), Mode(3, 1440, 3120, 59.94f), Mode(4, 1440, 3120, 48f))
        assertEquals(3, modeFor(Rate.Sixty, modes, current = 1))
        assertEquals(1, modeFor(Rate.High, modes, current = 3))
        assertEquals("nothing to pick", 0, modeFor(Rate.Free, modes, current = 1))
        assertEquals("a 60 Hz screen stays", 7, modeFor(Rate.High, listOf(Mode(7, 720, 1280, 60f)), current = 7))
    }
}
