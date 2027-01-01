package dev.omalauncher.speed

import dev.omalauncher.system.PowerSaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTest {
    @Test fun theFewestThreadsThatAreAboutAsFastWin() {
        assertEquals(6, fewestFast(mapOf(2 to 300L, 4 to 200L, 6 to 150L, 8 to 149L)))
        assertEquals("a tie goes to less heat", 2, fewestFast(mapOf(2 to 103L, 4 to 100L, 6 to 140L)))
        assertEquals(null, fewestFast(emptyMap()))
    }

    @Test fun framesAreCountedAgainstTheirOwnDeadline() {
        val tally = FrameTally()
        for (ms in 1..100) tally.add(took = ms * MS, due = 95 * MS)
        val sum = tally.sum()!!
        assertEquals(100, sum.frames)
        assertEquals(50.0, sum.half, 0.01)
        assertEquals(95.0, sum.most, 0.01)
        assertEquals(5.0, sum.late, 0.01)
    }

    @Test fun noFramesNoSum() = assertEquals(null, FrameTally().sum())

    @Test fun androidLimitsTheAppWhenRestrictedOrRarelyUsed() {
        assertEquals(BackgroundLimit.None, BackgroundLimit.of(restricted = false, bucket = 5))
        assertEquals("the home app", BackgroundLimit.None, BackgroundLimit.of(restricted = false, bucket = 10))
        assertEquals(BackgroundLimit.Asleep, BackgroundLimit.of(restricted = false, bucket = 45))
        assertEquals(BackgroundLimit.Asleep, BackgroundLimit.of(restricted = false, bucket = 40))
        assertEquals(BackgroundLimit.Restricted, BackgroundLimit.of(restricted = true, bucket = 5))
    }

    @Test fun aHotPhoneSparesItselfWhateverWasPicked() {
        assertTrue(PowerSaver.spares(saver = false, plugged = true, onBattery = "full", hot = true))
        assertFalse(PowerSaver.spares(saver = false, plugged = true, onBattery = "less", hot = false))
    }

    @Test fun aHotPhoneRunsOneBoxUnlessFewerWerePicked() {
        assertEquals(0, boxesAtOnce(picked = 0, hot = false))
        assertEquals(3, boxesAtOnce(picked = 3, hot = false))
        assertEquals(1, boxesAtOnce(picked = 0, hot = true))
        assertEquals(1, boxesAtOnce(picked = 3, hot = true))
    }

    @Test fun theBoostStaysOnlyWhereItHelped() {
        assertTrue(helped(without = 100, with = 90))
        assertFalse(helped(without = 100, with = 97))
        assertFalse(helped(without = 100, with = 120))
    }

    private companion object {
        const val MS = 1_000_000L
    }
}
