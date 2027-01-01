package dev.omalauncher.skydive

import dev.omalauncher.skydive.Ongoing.Ended
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OngoingTest {
    private var clock = 0L
    private val did = ArrayList<String>()
    private var pace = 1f

    private fun run(
        o: Ongoing,
        shows: (String) -> Boolean = { false },
        looks: () -> Int? = { null },
        holds: () -> Boolean = { false },
        leastMs: Long = 0,
        step: (List<String>) -> String? = { null },
    ) = runBlocking {
        Repeats(
            step = { words -> step(words).also { if (it == null) did += words.joinToString(" ") + " at " + clock / 1000 } },
            shows = { shows(it) },
            looks = { looks() },
            holds = { holds() },
            pace = { pace },
            now = { clock },
            sleep = { clock += it },
        ).run(o, leastMs = leastMs)
    }

    @Test fun itsReadOffOneLine() {
        assertEquals(Ongoing(listOf(listOf("scroll", "down")), 5_000), Ongoing.read("5 scroll down"))
        assertEquals(Ongoing(listOf(listOf("tap", "text", "Next"), listOf("wait")), 3_000, "The end"), Ongoing.read("3 tap \"Next\"; wait UNTIL \"The end\""))
        assertEquals("a semicolon in quotes is the text's", listOf(listOf("tap", "text", "a; b")), Ongoing.read("2 tap \"a; b\"")?.steps)
        assertEquals("never faster than a screen can follow", 500L, Ongoing.read("0 scroll down")?.everyMs)
        assertEquals("with no pace it takes the usual one", Ongoing(listOf(listOf("scroll", "down")), Ongoing.USUAL_MS), Ongoing.read("scroll down"))
        assertNull(Ongoing.read("5 dance"))
        assertNull(Ongoing.read("5"))
    }

    @Test fun itGoesOnAtItsPaceUntilTheTimeIsUp() {
        val end = run(Ongoing(listOf(listOf("scroll", "down")), 5_000))
        assertEquals(Ended.Enough, end)
        assertEquals(listOf("scroll down at 0", "scroll down at 5", "scroll down at 10"), did.take(3))
        assertEquals(Ongoing.MOST_MS / 5_000, did.size.toLong())
    }

    @Test fun fasterAndSlowerCountFromTheNextRound() {
        run(Ongoing(listOf(listOf("scroll", "down")), 4_000)) {
            pace = 2f
            null
        }
        assertEquals(listOf("scroll down at 0", "scroll down at 2", "scroll down at 4"), did.take(3))
    }

    @Test fun aFeedThatLoadsForAMomentDoesntEndIt() {
        var n = 0
        val end = run(Ongoing(listOf(listOf("scroll", "down")), 1_000)) { if (++n % 4 == 0 || n > 20) "nothing more to scroll" else null }
        assertEquals(Ended.Over("nothing more to scroll"), end)
        assertEquals("15 rounds went through before it was really over", 15, did.size)
    }

    @Test fun itEndsWhenWhatItWaitsForShows() {
        val end = run(Ongoing(listOf(listOf("wait")), 10_000, "Arriving"), shows = { it == "Arriving" && clock >= 30_000 })
        assertEquals(Ended.Shown("Arriving"), end)
        assertEquals(30_000, clock)
    }

    @Test fun whatNeedsAYesStopsIt() {
        val end = run(Ongoing(listOf(listOf("scroll", "down"), listOf("tap", "text", "Send")), 1_000)) { if (it[0] == "tap") Spot.ASKS + "Send" else null }
        assertEquals(Ended.Asks("Send"), end)
        assertEquals(1, did.size)
    }

    @Test fun itCanWaitForAnyChange() {
        assertEquals(Ongoing(listOf(listOf("wait")), 30_000, changes = true), Ongoing.read("30 wait UNTIL CHANGED"))
        val end = run(Ongoing(listOf(listOf("wait")), 30_000, changes = true), looks = { if (clock < 95_000) 5 else 4 })
        assertEquals(Ended.Changed, end)
        assertEquals(120_000, clock)
    }

    @Test fun aScreenThatChangesAllTheTimeIsntReportedEverySecond() {
        assertEquals(Ended.Changed, run(Ongoing(listOf(listOf("wait")), 5_000, changes = true), looks = { (clock / 1000).toInt() }, leastMs = 60_000))
        assertEquals(60_000, clock)
    }

    @Test fun whatCantBeReadIsLookedAtNowAndThen() {
        assertEquals(Ended.Changed, run(Ongoing(listOf(listOf("wait")), 30_000, changes = true)))
        assertEquals(Repeats.BLIND_MS, clock)
    }

    @Test fun itRestsWhileSomethingElseIsSaidOrDone() {
        run(Ongoing(listOf(listOf("scroll", "down")), 5_000), holds = { clock in 6_000..20_000 })
        assertEquals(listOf("scroll down at 0", "scroll down at 5", "scroll down at 20"), did.take(3))
    }
}
