package dev.omalauncher.hidden

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class FreshPortTest {
    private val asked = ArrayList<Int?>()
    private val used = ArrayList<Int>()
    private var restarts = 0

    private fun reach(
        vararg found: Int?,
        restarts: Boolean = true,
        use: (Int) -> String,
    ): String? =
        runBlocking {
            val ports = found.iterator()
            throughFreshPort<Int, String>(
                next = { refused ->
                    asked += refused
                    if (ports.hasNext()) ports.next() else null
                },
                startAgain = { restarts.also { if (it) this@FreshPortTest.restarts++ } },
            ) { port ->
                used += port
                use(port)
            }
        }

    private fun shutAt(vararg shut: Int): (Int) -> String = { if (it in shut) throw ConnectException("refused") else "in at $it" }

    @Test fun anOpenPortIsUsedAtOnce() {
        assertEquals("in at 1", reach(1, use = shutAt()))
        assertEquals(listOf(null), asked)
        assertEquals(0, restarts)
    }

    @Test fun aPortFromBeforeMakesItLookForTheNewOne() {
        assertEquals("in at 2", reach(1, 2, use = shutAt(1)))
        assertEquals(listOf(null, 1), asked)
        assertEquals(0, restarts)
    }

    @Test fun withNoOtherPortDebuggingStartsAgainOnce() {
        assertEquals("in at 3", reach(1, null, 3, use = shutAt(1)))
        assertEquals(1, restarts)
        assertEquals(listOf(1, 3), used)
    }

    @Test fun whenNothingAnswersItSaysWhatWentWrong() {
        assertThrows(ConnectException::class.java) { reach(1, null, null, use = shutAt(1)) }
        assertEquals(1, restarts)
        assertThrows(ConnectException::class.java) { reach(1, null, restarts = false, use = shutAt(1)) }
    }

    @Test fun nothingFoundStartsAgainOnceToo() {
        assertEquals("in at 1", reach(null, 1, use = shutAt()))
        assertEquals(1, restarts)
        assertNull(reach(null, null, null, use = shutAt()))
    }

    @Test fun otherTroubleIsntTriedAgain() {
        assertThrows(IOException::class.java) { reach(1, 2) { throw IOException("not let in") } }
        assertEquals(listOf(1), used)
    }
}
