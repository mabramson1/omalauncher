package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListingTest {
    private val surface = ScreenNode("SurfaceView", "", "", "", listOf(0, 0, 1000, 2000), click = true)

    private fun word(said: String) = ScreenNode("Word", said, "", "", listOf(0, 0, 100, 40), click = true, pictured = true)

    private fun view(vararg nodes: ScreenNode) = ScreenView(ScreenApp("a.game", "Game"), 1000, 2000, false, nodes.toList())

    @Test fun wordsReadOffItLeaveAPictureAPicture() {
        val v = view(surface)
        assertTrue(Listing.bare(v))
        val written = v.with(listOf(word("Play Hand"), word("Discard"), word("Shop"), word("300")), listOf(7, 8, 9, 10))
        assertTrue(Listing.bare(written))
        assertEquals(listOf(0, 7, 8, 9, 10), written.ids)
        assertEquals(v, written.listed())
        assertFalse(Listing.bare(view(surface, word("x").copy(pictured = false))))
    }
}
