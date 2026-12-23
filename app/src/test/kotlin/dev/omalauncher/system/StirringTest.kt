package dev.omalauncher.system

import org.junit.Assert.assertEquals
import org.junit.Test

class StirringTest {
    private val spinner = Stirring.Source(3, "android.widget.ProgressBar", 1)
    private val list = Stirring.Source(3, "androidx.recyclerview.widget.RecyclerView", 1)
    private val s = Stirring()

    private fun run(
        by: Stirring.Source,
        from: Long,
        to: Long,
    ) {
        for (t in from..to step 100) s.changed(t, by)
    }

    @Test fun whatNeverStopsMovingIsNoNews() {
        run(spinner, 1_000, 5_000)
        assertEquals(5_000L, s.at)
        assertEquals(1_700L, s.newsAt)
    }

    @Test fun somethingElseOnTheSameScreenIs() {
        run(spinner, 1_000, 5_000)
        s.changed(5_050, list)
        run(spinner, 5_100, 5_300)
        assertEquals(5_050L, s.newsAt)
        s.changed(5_400)
        assertEquals(5_400L, s.newsAt)
    }

    @Test fun aListStillScrollingFromAnActionIs() {
        s.acted(1_000)
        run(list, 900, 2_500)
        assertEquals(2_500L, s.newsAt)
        run(list, 2_600, 6_000)
        assertEquals(3_800L, s.newsAt)
    }

    @Test fun afterAPauseItCountsAgain() {
        run(spinner, 1_000, 5_000)
        s.changed(5_400, spinner)
        assertEquals(5_400L, s.newsAt)
    }
}
