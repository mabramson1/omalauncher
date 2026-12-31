package dev.omalauncher.ui.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReachTest {
    private val usual = Reach(1f)
    private val easy = Reach(2f)
    private val firm = Reach(0.5f)

    @Test fun theUsualSensitivityIsHowItAlwaysWas() {
        assertEquals(800f, usual.flung, 0f)
        assertEquals(48.dp, usual.action)
        assertFalse(usual.opens(at = 0.29f, velocity = 0f, fromOpen = false, part = 0.3f))
        assertTrue(usual.opens(at = 0.31f, velocity = 0f, fromOpen = false, part = 0.3f))
        assertFalse(usual.opens(at = 0.69f, velocity = 0f, fromOpen = true, part = 0.3f))
        assertTrue(usual.opens(at = 0.71f, velocity = 0f, fromOpen = true, part = 0.3f))
    }

    @Test fun moreSensitiveNeedsLessOfADragBothWays() {
        assertTrue(easy.opens(at = 0.16f, velocity = 0f, fromOpen = false, part = 0.3f))
        assertFalse(easy.opens(at = 0.84f, velocity = 0f, fromOpen = true, part = 0.3f))
        assertTrue(easy.opens(at = 0.01f, velocity = 500f, fromOpen = false, part = 0.3f))
        assertEquals(24.dp, easy.action)
    }

    @Test fun lessSensitiveStillOpensAndCloses() {
        assertFalse(firm.opens(at = 0.55f, velocity = 1500f, fromOpen = false, part = 0.3f))
        assertTrue(firm.opens(at = 0.65f, velocity = 0f, fromOpen = false, part = 0.3f))
        assertTrue(firm.opens(at = 0.45f, velocity = 0f, fromOpen = true, part = 0.3f))
        assertFalse(firm.opens(at = 0.35f, velocity = 0f, fromOpen = true, part = 0.3f))
    }

    @Test fun theDrawerFollowsTheWayTheFingerWent() {
        assertEquals(0.2f, usual.drawer(up = true), 0f)
        assertEquals(0.2f, usual.drawer(up = false), 0f)
        assertEquals(0.1f, easy.drawer(up = true), 0f)
        assertEquals(0.4f, easy.drawer(up = false), 0f)
    }

    @Test fun aPageTurnsHalfWayAtTheUsualSensitivityAndNeverPastMostOfIt() {
        assertEquals(0.5f, usual.page, 0f)
        assertEquals(0.25f, easy.page, 0f)
        assertEquals(0.8f, firm.page, 0f)
    }
}
