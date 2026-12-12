package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StackDropTest {
    @Test fun onlyTheMiddleOfAWidgetStacks() {
        val tile = IntRect(0, 0, 300, 150).middle()
        assertTrue(tile.has(Offset(150f, 75f)))
        assertFalse("near an edge it swaps, as before", tile.has(Offset(40f, 75f)))
        assertFalse(tile.has(Offset(150f, 140f)))
    }
}
