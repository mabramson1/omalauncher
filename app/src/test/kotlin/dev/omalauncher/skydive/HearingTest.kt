package dev.omalauncher.skydive

import dev.omalauncher.skydive.Hearing.Settles
import org.junit.Assert.assertEquals
import org.junit.Test

class HearingTest {
    private var clock = 0L
    private var due: Pair<Long, () -> Unit>? = null
    private var speaking = false
    private val taken = ArrayList<String>()
    private val hearing =
        Hearing(
            now = { clock },
            later = { ms, run ->
                val mine = clock + ms to run
                due = mine
                val drop = { if (due === mine) due = null }
                drop
            },
            speaking = { speaking },
        ) { text, _ -> taken += "$text at $clock" }

    private fun until(ms: Long) {
        while (true) {
            val (at, run) = due ?: break
            if (at > ms) break
            clock = maxOf(clock, at)
            due = null
            run()
        }
        clock = ms
    }

    private fun piece(
        at: Long,
        text: String,
        settles: Settles = Settles.Usual,
        goesOn: Boolean = false,
        saidFor: Long = 600,
    ) {
        until(at - saidFor)
        speaking = true
        until(at)
        speaking = goesOn
        hearing.piece(text, at - 250, settles, goesOn)
    }

    @Test fun piecesWithShortPausesAreOneRequest() {
        piece(2_300, "Text Dana that I'm running late and")
        piece(4_400, "tell her to start without me.", saidFor = 1_500)
        piece(5_000, "because the consult", saidFor = 500)
        until(20_000)
        assertEquals(listOf("Text Dana that I'm running late and tell her to start without me. because the consult at 6150"), taken)
    }

    @Test fun nothingIsTakenWhileTheUserTalks() {
        piece(2_000, "open my calendar")
        speaking = true
        until(8_000)
        assertEquals(emptyList<String>(), taken)
        speaking = false
        piece(8_000, "and find the tumor board")
        until(20_000)
        assertEquals(1, taken.size)
    }

    @Test fun aLongSentenceComesInPartsAndStaysWhole() {
        piece(6_000, "Open my calendar and find the tumor board meeting next week", goesOn = true)
        piece(11_000, "then text Dana that I will be late", goesOn = true)
        until(13_000)
        assertEquals(emptyList<String>(), taken)
        piece(13_000, "and order my usual coffee")
        until(20_000)
        assertEquals(1, taken.size)
        assertEquals(true, taken[0].startsWith("Open my calendar and find the tumor board meeting next week then text Dana that I will be late and order my usual coffee"))
    }

    @Test fun theEndOfALongSentenceCanComeWithoutWords() {
        piece(6_000, "Open my calendar and find the tumor board meeting", goesOn = true)
        piece(6_400, "", saidFor = 0)
        until(20_000)
        assertEquals(listOf("Open my calendar and find the tumor board meeting at 7050"), taken)
        piece(21_000, "")
        until(30_000)
        assertEquals(1, taken.size)
    }

    @Test fun aShortCommandIsDoneAtOnce() {
        piece(1_000, "stop", Settles.Now)
        assertEquals(listOf("stop at 1000"), taken)
        piece(2_000, "open Maps", Settles.Soon)
        until(5_000)
        assertEquals("open Maps at 2300", taken[1])
    }

    @Test fun stopDropsWhatWasBeingSaid() {
        piece(1_000, "text Dana that")
        piece(2_000, "stop", Settles.Now)
        until(9_000)
        assertEquals(listOf("stop at 2000"), taken)
    }

    @Test fun whatWasBegunShortCanGoOn() {
        piece(1_000, "open my calendar", Settles.Soon)
        piece(2_500, "and find the tumor board meeting", saidFor = 1_300)
        until(9_000)
        assertEquals(1, taken.size)
    }

    @Test fun aRoomThatNeverGoesQuietDoesntKeepItForever() {
        piece(1_000, "order a coffee")
        speaking = true
        until(Hearing.MOST_MS + 5_000)
        assertEquals(1, taken.size)
    }
}
