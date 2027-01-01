package dev.omalauncher.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LandingTest {
    private var now = 1_000L

    private fun landing() = Landing("haptics") { now }

    @Test fun onlyTheFirstRowThatShowsIsLandedOn() {
        val landing = landing()
        assertTrue(landing.claim())
        assertFalse(landing.claim())
        assertFalse(landing.waits())
    }

    @Test fun itWaitsFromWhenThePageIsUpAndNotForever() {
        val landing = landing()
        now += 60_000
        assertTrue("a page slow to open", landing.waits())
        now += 60_000
        assertFalse(landing.waits())
        assertFalse(landing.claim())
    }
}
