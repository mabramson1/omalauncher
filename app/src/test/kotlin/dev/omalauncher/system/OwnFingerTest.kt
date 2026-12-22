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
        assertTrue(finger.touched(1_010))
        assertTrue(finger.touched(1_400))
        assertTrue(finger.touched(5_020))
        assertFalse(finger.touched(900))
        assertFalse(finger.touched(3_000))
    }
}
