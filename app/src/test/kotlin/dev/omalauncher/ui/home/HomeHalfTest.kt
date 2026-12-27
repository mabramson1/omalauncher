package dev.omalauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeHalfTest {
    @Test fun aSwipeBelongsToTheHalfItStartsOn() {
        assertEquals(HomeHalf.Left, HomeHalf.at(0f, 1080))
        assertEquals(HomeHalf.Left, HomeHalf.at(539f, 1080))
        assertEquals(HomeHalf.Right, HomeHalf.at(540f, 1080))
        assertEquals(HomeHalf.Right, HomeHalf.at(1079f, 1080))
    }

    @Test fun aHalfDoesItsOwnOrWhatSwipeDownDoes() {
        assertEquals("controls.owl", HomeHalf.Left.choice("same", "controls.owl"))
        assertEquals("none", HomeHalf.Left.choice("none", "controls.owl"))
        assertEquals("lock", HomeHalf.Right.choice("lock", "none"))
    }

    @Test fun theSplitShadeSetBeforeStillSplits() {
        assertEquals("notifications", HomeHalf.Left.choice("same", "split-shade"))
        assertEquals("quick-settings", HomeHalf.Right.choice("same", "split-shade"))
        assertEquals("voice", HomeHalf.Right.choice("voice", "split-shade"))
        assertEquals("notifications", HomeHalf.Left.choice("notifications", "split-shade"))
    }
}
