package dev.omalauncher.page

import org.junit.Assert.assertEquals
import org.junit.Test

class RestsAwayTest {
    private class Due(
        val ms: Long,
        val run: () -> Unit,
    )

    private var due: Due? = null
    private var asked = true
    private var busy = false
    private var rested = 0
    private val rests =
        RestsAway(
            later = { ms, run ->
                val mine = Due(ms, run)
                due = mine
                { if (due === mine) due = null }
            },
            wanted = { asked },
            busy = { busy },
            rest = { rested++ },
        )

    private fun passes() = due?.also { due = null }?.run?.invoke()

    @Test fun aMinuteAfterLeavingItRests() {
        rests.left()
        assertEquals(60_000L, due?.ms)
        assertEquals(0, rested)
        passes()
        assertEquals(1, rested)
        passes()
        assertEquals(1, rested)
    }

    @Test fun comingBackInTimeKeepsItGoing() {
        rests.left()
        rests.back()
        passes()
        assertEquals(0, rested)
    }

    @Test fun whatIsStillUsedIsLeftAlone() {
        busy = true
        rests.left()
        passes()
        passes()
        assertEquals(0, rested)
        busy = false
        passes()
        assertEquals(1, rested)
    }

    @Test fun nothingRestsUnlessAskedTo() {
        asked = false
        rests.left()
        assertEquals(null, due)
        asked = true
        rests.left()
        asked = false
        passes()
        assertEquals(0, rested)
    }
}
