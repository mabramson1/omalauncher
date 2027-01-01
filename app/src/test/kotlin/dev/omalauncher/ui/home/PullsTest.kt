package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PullsTest {
    private var pulled = 0f
    private var turns = 0
    private val pulls = Pulls({ pulled += it }, { turns++ })

    private fun drag(
        moved: Float,
        left: Float,
        source: NestedScrollSource = NestedScrollSource.UserInput,
    ) = pulls.onPostScroll(Offset(0f, moved), Offset(0f, left), source).y

    private fun lift() = runBlocking { pulls.onPreFling(Velocity.Zero) }

    @Test fun aListWithNothingToScrollLetsItsStackTurn() {
        assertEquals(-20f, drag(0f, -20f))
        assertEquals(-30f, drag(0f, -30f))
        lift()
        assertEquals(-50f, pulled)
        assertEquals(1, turns)
    }

    @Test fun aListThatScrolledKeepsTheWholeDrag() {
        assertEquals(0f, drag(-20f, 0f))
        assertEquals(0f, drag(0f, -90f))
        lift()
        assertEquals(0f, pulled)
        assertEquals(0, turns)
        drag(0f, -40f)
        lift()
        assertEquals(1, turns)
    }

    @Test fun aFlingsEndTurnsNothing() {
        assertEquals(0f, drag(0f, -90f, NestedScrollSource.SideEffect))
        assertEquals(0f, pulled)
    }
}
