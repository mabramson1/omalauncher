package dev.omalauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Test

class AppWidgetCellsTest {
    @Test fun takesTheFewestCellsThatHoldTheWidget() {
        assertEquals(1, cellsFor(100, 110f, 10))
        assertEquals(2, cellsFor(101, 110f, 10))
        assertEquals(2, cellsFor(210, 110f, 10))
        assertEquals(3, cellsFor(211, 110f, 10))
    }

    @Test fun neverLessThanOneCell() {
        assertEquals(1, cellsFor(0, 110f, 10))
        assertEquals(1, cellsFor(-5, 110f, 10))
        assertEquals(1, cellsFor(300, 0f, 10))
    }
}
