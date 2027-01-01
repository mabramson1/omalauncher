package dev.omalauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StacksTest {
    private fun widget(name: String) = WidgetItem(WidgetSpec(File(name), name, 1, 0, null))

    @Test fun stackedWidgetsShowAsOneTileAndALoneOneStandsAlone() {
        val entries = listOf(StackEntry("stack:a", 2, listOf("x.owl", "y.owl"), shown = 1), StackEntry("stack:b", 1, listOf("z.owl", "gone.owl")))
        val grouped = Stacks.group(entries, listOf("x.owl", "y.owl", "z.owl", "w.owl").map(::widget)) { it.page }
        val stack = grouped.filterIsInstance<StackItem>().single()
        assertEquals(listOf("x.owl", "y.owl"), stack.members.map { it.key })
        assertEquals("y.owl", stack.top.key)
        assertEquals(2, stack.page)
        assertEquals(setOf("z.owl", "w.owl", "stack:a"), grouped.map { it.key }.toSet())
    }

    @Test fun onlyWidgetsStack() {
        assertTrue(Stacks.stackable(widget("a.owl")))
        assertFalse(Stacks.stackable(Shortcut("app", 1, "app")))
    }
}
