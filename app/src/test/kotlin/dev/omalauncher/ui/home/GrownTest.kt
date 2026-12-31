package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class GrownTest {
    private val box = Rect(100f, 200f, 400f, 800f)
    private val whole = Rect(0f, 0f, 1000f, 2000f)

    @Test fun itStartsOnTheBoxAndEndsOnTheWholeScreen() {
        assertEquals(box, grown(box, whole, 0f))
        assertEquals(whole, grown(box, whole, 1f))
        assertEquals(Rect(50f, 100f, 700f, 1400f), grown(box, whole, 0.5f))
    }

    @Test fun withoutAPlaceToComeFromItGrowsFromTheMiddle() {
        assertEquals(Rect(450f, 900f, 550f, 1100f), grown(Rect.Zero, whole, 0f))
        assertEquals(whole, grown(Rect.Zero, whole, 1f))
    }
}
