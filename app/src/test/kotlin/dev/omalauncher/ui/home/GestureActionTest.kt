package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import dev.omalauncher.system.SystemShade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GestureActionTest {
    @Test fun readsWhatItWrites() {
        val actions =
            listOf(
                GestureAction.Nothing,
                GestureAction.Lock,
                GestureAction.Drawer,
                GestureAction.Voice,
                GestureAction.Settings,
                GestureAction.Panel("my-panel.owl"),
                GestureAction.App("com.android.chrome"),
                GestureAction.App("com.android.chrome/com.google.android.apps.chrome.Main"),
                GestureAction.Listed("a:com.android.settings/.Settings"),
                GestureAction.Listed("l:org.gimp.GIMP"),
                GestureAction.Shade(SystemShade.Notifications),
                GestureAction.Shade(SystemShade.QuickSettings),
                GestureAction.Command("btop"),
                GestureAction.Prompt("summarize my day"),
            )
        for (a in actions) assertEquals(a, GestureAction.parse(GestureAction.write(a)))
    }

    @Test fun anEmptyActionDoesNothing() {
        for (c in listOf("", " ", "none", "app:", "run:  ", "ask:")) assertEquals(c, GestureAction.Nothing, GestureAction.parse(c))
        assertEquals(GestureAction.Prompt("what's next?"), GestureAction.parse(" ask: what's next? "))
    }

    @Test fun aSplitShadeOnAnyOtherGestureIsTheNotifications() = assertEquals(GestureAction.Shade(SystemShade.Notifications), GestureAction.parse("split-shade"))

    @Test fun twoFingersTellASwipeFromAPinch() {
        val start = FingerSpread.of(listOf(Offset(300f, 1000f), Offset(500f, 1000f)))
        assertEquals(100f, start.span, 0.01f)
        val travel = 150f
        assertEquals(FingerSpread.UP, FingerSpread.slot(start, FingerSpread.of(listOf(Offset(300f, 800f), Offset(500f, 800f))), travel))
        assertEquals(FingerSpread.DOWN, FingerSpread.slot(start, FingerSpread.of(listOf(Offset(305f, 1200f), Offset(495f, 1200f))), travel))
        val wide = FingerSpread.of(listOf(Offset(100f, 1000f), Offset(700f, 1000f)))
        assertEquals(FingerSpread.PINCH, FingerSpread.slot(wide, FingerSpread.of(listOf(Offset(350f, 1000f), Offset(450f, 1000f))), travel))
        assertNull("a small move is nothing yet", FingerSpread.slot(start, FingerSpread.of(listOf(Offset(300f, 950f), Offset(500f, 950f))), travel))
    }

    @Test fun onlyAMostlyUpwardDragOnAnAppIsASwipeUp() {
        assertEquals(true, isSwipeUp(0f, -40f))
        assertEquals(true, isSwipeUp(15f, -40f))
        assertEquals(false, isSwipeUp(30f, -40f))
        assertEquals(false, isSwipeUp(0f, 40f))
        assertEquals(false, isSwipeUp(-60f, -10f))
    }
}
