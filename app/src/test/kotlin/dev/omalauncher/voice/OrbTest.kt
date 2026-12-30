package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbTest {
    private val microphone = setOf(Orb.WakeWord, Orb.FollowUp, Orb.Conversation, Orb.BargeIn)

    @Test fun lowEnergyRestsWhateverListensByItself() {
        for (o in microphone) {
            assertTrue(o.name, Orb.does(o) { it != Orb.LowEnergy })
            assertFalse(o.name, Orb.does(o) { true })
        }
    }

    @Test fun lowEnergyLeavesTheRestAlone() {
        val same = Orb.entries - Orb.RUNS_UNASKED
        assertEquals(same, same.filter { o -> Orb.does(o) { true } })
        assertTrue(Orb.Skydive in same)
    }

    @Test fun nothingOffComesOn() = assertTrue(Orb.entries.none { o -> Orb.does(o) { it == Orb.LowEnergy && o != Orb.LowEnergy } })

    @Test fun lowEnergyIsOffUntilChosen() = assertFalse(Orb.LowEnergy.default)
}
