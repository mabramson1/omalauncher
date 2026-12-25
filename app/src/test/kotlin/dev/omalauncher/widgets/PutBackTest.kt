package dev.omalauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Test

class PutBackTest {
    private fun app(
        key: String,
        folder: String? = null,
        page: Int = 1,
    ) = Shortcut(key, page, key, folder = folder)

    private fun back(
        before: List<Shortcut>,
        now: List<Shortcut>,
        vararg keys: String,
    ) = putBack(before, now, keys.toSet()) { it.key }

    @Test fun aFolderComesBackWithItsAppsInOrder() {
        val before = listOf(app("a", "f"), app("x"), app("b", "f"), app("c", "f"))
        assertEquals(before, back(before, listOf(app("x")), "f", "a", "b", "c"))
    }

    @Test fun anAppLeftOverFromATwoAppFolderGoesBackIntoIt() {
        val before = listOf(app("a", "f"), app("b", "f"))
        assertEquals(before, back(before, listOf(app("b")), "f", "a", "b"))
    }

    @Test fun whatChangedSinceStays() {
        val before = listOf(app("a"), app("moved"), app("gone"))
        val now = listOf(app("moved", page = 3), app("new"))
        assertEquals(listOf(app("a"), app("moved", page = 3), app("new")), back(before, now, "a"))
    }

    @Test fun aStackComesBackWithTheTileTakenOffIt() {
        val before = listOf(StackEntry("s", 2, listOf("clock", "appwidget:7"), shown = 1), StackEntry("other", 1, listOf("a", "b")))
        val now = listOf(StackEntry("other", 1, listOf("a", "b"), shown = 1))
        assertEquals(listOf(before[0], now[0]), putBack(before, now, setOf("s")) { it.key })
    }
}
