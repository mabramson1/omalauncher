package dev.omalauncher.system

import org.junit.Assert.assertEquals
import org.junit.Test

class PaceTest {
    private var clock = 5_000L
    private val pace = Pace(350) { clock }

    @Test fun onlyWhatIsLeftIsWaited() {
        assertEquals(0, pace.left())
        pace.took()
        assertEquals(350, pace.left())
        clock += 300
        assertEquals(50, pace.left())
        clock += 60
        assertEquals(0, pace.left())
    }
}
