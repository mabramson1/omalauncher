package dev.omalauncher.ui.settings

import dev.omalauncher.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val all =
        listOf(
            SettingsHit(SettingsPage.Style, "icon size", "how big home's app icons are"),
            SettingsHit(SettingsPage.Performance, "frame rate", "how often home is drawn; 120 Hz"),
            SettingsHit(SettingsPage.Gestures, "haptic strength", "vibration, buzz"),
            SettingsHit(SettingsPage.Linux, "child process limit", "phantom processes"),
            SettingsHit(SettingsPage.Style, "home columns", "the grid"),
        )

    private fun titles(query: String) = searchSettings(all, query).map { it.title }

    @Test fun everyWordHasToMatchSomewhere() {
        assertEquals(listOf("icon size"), titles("icon size"))
        assertEquals(listOf("icon size"), titles("  SIZE  ico"))
        assertEquals(listOf("haptic strength"), titles("vibra"))
        assertEquals(listOf("child process limit"), titles("phantom"))
        assertTrue(titles("icon printer").isEmpty())
    }

    @Test fun aTitleComesBeforeADescription() {
        assertEquals(listOf("home columns", "icon size", "frame rate"), titles("home"))
    }

    @Test fun nothingTypedFindsNothing() {
        assertTrue(titles("").isEmpty())
        assertTrue(titles("   ").isEmpty())
    }
}
