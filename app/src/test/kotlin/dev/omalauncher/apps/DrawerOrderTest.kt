package dev.omalauncher.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerOrderTest {
    private class App(
        val name: String,
        val used: Long?,
        val since: Long,
    )

    private val apps = listOf(App("Calendar", null, 30), App("Chrome", 500, 10), App("Maps", 900, 20))

    private fun order(sort: String) = drawerOrder(apps, sort, { it.used }, { it.since }).map { it.name }

    @Test fun byNameTheyStayAsTheyCome() = assertEquals(listOf("Calendar", "Chrome", "Maps"), order("name"))

    @Test fun theLastUsedComeFirstAndTheRestByName() = assertEquals(listOf("Maps", "Chrome", "Calendar"), order("used"))

    @Test fun theNewestInstallsComeFirst() = assertEquals(listOf("Calendar", "Maps", "Chrome"), order("new"))
}
