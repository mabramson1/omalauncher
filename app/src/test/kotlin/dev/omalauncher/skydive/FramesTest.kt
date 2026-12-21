package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FramesTest {
    private fun view(vararg nodes: ScreenNode) = ScreenView(ScreenApp("a", "A"), 1000, 2000, false, nodes.toList())

    private fun button(vararg bounds: Int) = ScreenNode("Button", "x", "", "", bounds.toList(), click = true)

    @Test fun earlierMomentsSitBesideAnUprightScreenAndBelowAWideOne() {
        val upright = Frames.layout(590, 1280, 2)
        assertEquals(1280, upright.height)
        assertTrue(upright.older.all { it.left > 590 && it.left + it.width <= upright.width && it.top + it.height <= 1280 })
        val wide = Frames.layout(1280, 590, 2)
        assertEquals(1280, wide.width)
        assertTrue(wide.older.all { it.top > 590 && it.left + it.width <= 1280 && it.top + it.height <= wide.height })
        assertEquals(590, Frames.layout(590, 1280, 0).width)
    }

    @Test fun onlyWhatCanBePressedIsNumberedAndNumbersDontOverlap() {
        val tags =
            Frames.tags(
                view(button(0, 0, 1000, 2000), button(100, 200, 400, 300), button(100, 200, 390, 290), ScreenNode("TextView", "text", "", "", listOf(0, 0, 100, 100)), button(0, 0, 4, 4)),
                500,
                1000,
                16f,
            )
        assertEquals(listOf("1", "2"), tags.map { it.text })
        assertEquals(50f, tags[0].x, 0.1f)
        assertEquals(100f, tags[0].y, 0.1f)
        assertTrue(tags[1].x >= tags[0].x + Frames.tagWidth("1", 16f))
    }

    @Test fun aChangeOnTheScreenIsMeasured() {
        fun screen(edge: Int) = Frames.glimpse(Pixels(240, 480, IntArray(240 * 480) { if (it / 240 < edge) 0xffffff else 0 }))
        assertEquals(0, Frames.changed(screen(100), screen(100)))
        assertEquals(50, Frames.changed(screen(0), screen(240)))
        assertEquals(100, Frames.changed(screen(0), screen(480)))
    }
}
