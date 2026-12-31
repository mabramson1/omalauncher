package dev.omalauncher.ui.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class IconFitTest {
    @Test fun theUsualSizeIsHowItAlwaysWas() {
        assertEquals(68f, iconFit(80.dp, 98.dp, 18.dp, full = false, size = 1f).value, 0.01f)
        assertEquals(76f, iconFit(80.dp, 98.dp, 18.dp, full = true, size = 1f).value, 0.01f)
    }

    @Test fun aBiggerIconStopsAtItsCell() {
        assertEquals(80f, iconFit(80.dp, 98.dp, 18.dp, full = false, size = 1.3f).value, 0.01f)
        assertEquals(40.8f, iconFit(80.dp, 98.dp, 18.dp, full = false, size = 0.6f).value, 0.01f)
    }

    @Test fun aTinyCellHasNoIconRatherThanANegativeOne() = assertEquals(0f, iconFit(80.dp, 10.dp, 18.dp, full = false, size = 1f).value, 0f)
}
