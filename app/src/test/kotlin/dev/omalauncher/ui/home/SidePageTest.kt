package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidePageTest {
    private class Home {
        var first = true
        var takes: SideSwipe.Takes = SideSwipe.Takes.Page
        val moves = ArrayList<Float>()
        val done = ArrayList<String>()
        val swipe =
            SideSwipe(
                atFirstPage = { first },
                takes = { takes },
                actsAt = 100f,
                began = { done += "began" },
                moved = { moves += it },
                let = { done += "let $it" },
            )

        fun leftOver(x: Float) = swipe.onPostScroll(Offset.Zero, Offset(x, 0f), NestedScrollSource.UserInput).x

        fun before(x: Float) = swipe.onPreScroll(Offset(x, 0f), NestedScrollSource.UserInput).x

        fun lift(v: Float = 0f) = runBlocking { swipe.onPreFling(Velocity(v, 0f)) }.x
    }

    @Test fun whatTheFirstPageCantUseMovesTheSidePage() {
        val h = Home()
        assertEquals(0f, h.before(30f))
        assertEquals(30f, h.leftOver(30f))
        assertEquals(20f, h.before(20f))
        assertEquals(-10f, h.before(-10f))
        assertEquals(900f, h.lift(900f))
        assertEquals(listOf(30f, 20f, -10f), h.moves)
        assertEquals(listOf("began", "let 900.0"), h.done)
    }

    @Test fun aDragThatStartedOnAnotherPageOnlyTurnsPages() {
        val h = Home()
        h.first = false
        assertEquals(0f, h.before(300f))
        h.first = true
        assertEquals(0f, h.leftOver(40f))
        assertEquals(0f, h.lift(900f))
        assertEquals(emptyList<Float>(), h.moves)
    }

    @Test fun aDragThatTurnedAPageDoesntOpenTheSidePageOnItsWayBack() {
        val h = Home()
        h.before(-50f)
        h.swipe.onPostScroll(Offset(-50f, 0f), Offset.Zero, NestedScrollSource.UserInput)
        assertEquals(0f, h.before(80f))
        assertEquals(0f, h.leftOver(30f))
        assertEquals(emptyList<Float>(), h.moves)
    }

    @Test fun anActionHappensOnceFarEnough() {
        val h = Home()
        h.takes = SideSwipe.Takes.Action { h.done += "did" }
        h.before(60f)
        assertEquals(60f, h.leftOver(60f))
        assertEquals(emptyList<String>(), h.done)
        h.before(50f)
        h.before(50f)
        assertEquals(200f, h.lift(200f))
        assertEquals(listOf("did"), h.done)
        assertEquals(emptyList<Float>(), h.moves)
    }

    @Test fun withNothingPickedTheSwipeIsLeftAlone() {
        val h = Home()
        h.takes = SideSwipe.Takes.Nothing
        h.before(60f)
        assertEquals(0f, h.leftOver(60f))
        assertEquals(0f, h.lift(200f))
    }

    @Test fun aFlingThatRunsOutDoesntCount() {
        val h = Home()
        assertEquals(0f, h.swipe.onPostScroll(Offset.Zero, Offset(40f, 0f), NestedScrollSource.SideEffect).x)
        assertEquals(emptyList<Float>(), h.moves)
    }

    @Test fun lettingGoGoesWhereItWasHeaded() {
        assertTrue(sideOpens(progress = 0.1f, velocity = 1500f, fromOpen = false))
        assertTrue(sideOpens(progress = 0.4f, velocity = 0f, fromOpen = false))
        assertFalse(sideOpens(progress = 0.1f, velocity = 0f, fromOpen = false))
        assertFalse(sideOpens(progress = 0.9f, velocity = -1500f, fromOpen = true))
        assertFalse(sideOpens(progress = 0.6f, velocity = 0f, fromOpen = true))
        assertTrue(sideOpens(progress = 0.95f, velocity = 0f, fromOpen = true))
    }
}
