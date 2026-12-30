package dev.omalauncher.page

import dev.omalauncher.page.PageTouch.Goes
import org.junit.Assert.assertEquals
import org.junit.Test

class PageTouchTest {
    private fun touch(anywhere: Boolean) = PageTouch(slop = 20f, handleWidth = 60f, handleHeight = 500f).also { it.anywhere = anywhere }

    @Test fun theAppGetsATapAndAScroll() {
        val t = touch(anywhere = true)
        assertEquals(Goes.App, t.down(500f, 900f, 1080, 2000))
        assertEquals(Goes.App, t.move(505f, 880f))
        assertEquals(Goes.App, t.move(480f, 600f))
        assertEquals(Goes.App, t.move(200f, 590f))
    }

    @Test fun aSwipeLeftTakesThePageAwayWhereTheAppHasNoUseForIt() {
        val t = touch(anywhere = true)
        t.down(800f, 900f, 1080, 2000)
        assertEquals(Goes.TakenFromApp, t.move(770f, 905f))
        assertEquals(Goes.Page, t.move(600f, 1200f))
        assertEquals(Goes.Page, t.move(900f, 1200f))
    }

    @Test fun elsewhereASwipeLeftIsTheApps() {
        val t = touch(anywhere = false)
        t.down(800f, 900f, 1080, 2000)
        assertEquals(Goes.App, t.move(500f, 905f))
        assertEquals(Goes.App, t.move(100f, 905f))
    }

    @Test fun aSwipeRightIsAlwaysTheApps() {
        val t = touch(anywhere = true)
        t.down(300f, 900f, 1080, 2000)
        assertEquals(Goes.App, t.move(400f, 905f))
        assertEquals(Goes.App, t.move(100f, 905f))
    }

    @Test fun theHandleMovesThePageInEveryApp() {
        val t = touch(anywhere = false)
        assertEquals(Goes.Page, t.down(1050f, 1000f, 1080, 2000))
        assertEquals(Goes.Page, t.move(1055f, 1300f))
        assertEquals(Goes.App, t.down(1050f, 200f, 1080, 2000))
        assertEquals(Goes.App, t.down(1000f, 1000f, 1080, 2000))
    }

    @Test fun asecondFingerKeepsTheTouchWithTheApp() {
        val t = touch(anywhere = true)
        t.down(800f, 900f, 1080, 2000)
        t.anotherFinger()
        assertEquals(Goes.App, t.move(500f, 905f))
    }
}

class KeyboardShownTest {
    private fun dump(
        display: Int,
        shown: Boolean,
    ) = "  mCurTokenDisplayId=$display\n    mCurClient=ClientState{1}\n      mInputShown=$shown\n"

    @Test fun onlyTheKeyboardOnThePagesDisplayCounts() {
        assertEquals(true, showsKeyboard(dump(4, shown = true), 4))
        assertEquals(false, showsKeyboard(dump(4, shown = false), 4))
        assertEquals(false, showsKeyboard(dump(0, shown = true), 4))
        assertEquals(false, showsKeyboard(dump(42, shown = true), 4))
    }
}
