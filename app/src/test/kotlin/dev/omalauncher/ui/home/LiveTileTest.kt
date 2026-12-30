package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTileTest {
    private val tile = Rect(20f, 100f, 1060f, 1900f)

    private fun lift(tappedAt: Float) = TerminalTiles.liftAndCut(aroundFinger(tile, tappedAt, 100f), imeHeight = 900, imeTarget = 900, windowHeight = 2400, margin = 20f, top = 80f, minHeight = 80f)

    @Test fun aFieldTheKeyboardLeavesInSightStaysWhereItIs() {
        assertEquals(0f to 0f, lift(tappedAt = 400f))
    }

    @Test fun aFieldUnderTheKeyboardComesUpAndTheAppKeepsItsSize() {
        assertEquals(170f to 0f, lift(tappedAt = 1600f))
    }

    @Test fun lettingGoOfThePagesLandsOnOne() {
        assertEquals(2, pageAfter(at = 2.2f, velocity = 0f, pages = 5))
        assertEquals(3, pageAfter(at = 2.6f, velocity = 0f, pages = 5))
        assertEquals(3, pageAfter(at = 2.1f, velocity = -2000f, pages = 5))
        assertEquals(1, pageAfter(at = 1.9f, velocity = 2000f, pages = 5))
        assertEquals(4, pageAfter(at = 4f, velocity = -2000f, pages = 5))
        assertEquals(0, pageAfter(at = 0f, velocity = 2000f, pages = 5))
    }

    @Test fun aFingerNearTheEdgeStaysInsideTheTile() {
        assertEquals(Rect(20f, 1800f, 1060f, 1900f), aroundFinger(tile, 1890f, 100f))
        assertEquals(Rect(20f, 100f, 1060f, 200f), aroundFinger(tile, 0f, 100f))
    }
}
