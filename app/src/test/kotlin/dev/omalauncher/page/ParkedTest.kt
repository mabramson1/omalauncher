package dev.omalauncher.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParkedTest {
    private val later = 1_000L + Parked.SETTLES_MS

    @Test fun whatIsOpenedFromOutsideComesOut() {
        val p = Parked()
        p.away(1_000, mapOf(7 to 10L), loaded = true)
        assertEquals(7, p.stirred(later, 7) { mapOf(7 to 10L) })
        assertEquals(7, p.stirred(later, null) { mapOf(7 to 20L) })
        assertEquals(9, p.stirred(later, null) { mapOf(7 to 20L, 9 to 10L) })
    }

    @Test fun otherAppsComingAndGoingDontMoveIt() {
        val p = Parked()
        p.away(1_000, mapOf(7 to 20L), loaded = true)
        assertNull(p.stirred(later, null) { mapOf(7 to 20L) })
        assertNull(p.stirred(later, null) { mapOf(7 to 10L) })
        assertNull(p.stirred(later, null) { emptyMap() })
    }

    @Test fun anAppLeftBeforeItLoadedStaysAwayLonger() {
        val p = Parked()
        p.away(1_000, mapOf(7 to 10L), loaded = false)
        assertNull(p.stirred(later, 7) { mapOf(7 to 20L) })
        assertEquals(7, p.stirred(1_000 + Parked.STILL_LOADING_MS, null) { mapOf(7 to 30L) })
    }

    @Test fun anAppFinishingItsStartAsItsLeftStaysAway() {
        val p = Parked()
        p.away(1_000, mapOf(7 to 10L), loaded = true)
        assertNull(p.stirred(2_000, 7) { mapOf(7 to 10L) })
        assertNull(p.stirred(2_500, null) { mapOf(7 to 20L) })
        assertNull(p.stirred(later, null) { mapOf(7 to 20L) })
    }

    @Test fun nothingMovesWhileItShows() {
        val p = Parked()
        assertNull(p.stirred(later, 7) { mapOf(7 to 30L) })
        p.away(1_000, mapOf(7 to 10L), loaded = true)
        p.outAgain()
        assertNull(p.stirred(later, 7) { mapOf(7 to 30L) })
    }
}
