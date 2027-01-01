package dev.omalauncher.system

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnFingerTest {
    @Test fun aTouchIsJudgedByWhenItWasNotByWhenItIsHeardOf() {
        val finger = OwnFinger()
        finger.down(1_000).until = 1_250
        finger.down(1_300).until = 1_550
        finger.down(5_000)
        assertTrue(finger.touched(1_010, SCREEN))
        assertTrue(finger.touched(1_400, SCREEN))
        assertTrue(finger.touched(5_020, SCREEN))
        assertFalse(finger.touched(900, SCREEN))
        assertFalse(finger.touched(3_000, SCREEN))
    }

    @Test fun anAppsButtonPressedForTheUserIsNotTheirTouch() {
        val finger = OwnFinger()
        finger.click(1_000).until = 2_100
        assertTrue(finger.touched(1_030, device = 0))
        assertTrue(finger.touched(2_000, device = 0))
        assertFalse("a real finger right after", finger.touched(1_300, SCREEN))
        assertFalse(finger.touched(3_000, device = 0))
    }

    private companion object {
        const val SCREEN = 4
    }
}
