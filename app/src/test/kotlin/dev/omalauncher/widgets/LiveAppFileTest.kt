package dev.omalauncher.widgets

import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.OwlKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAppFileTest {
    private val key = "a:com.android.chrome/com.google.android.apps.chrome.Main"

    @Test fun everyPlaceGetsAFileThatCompiles() {
        for (kind in listOf(OwlKind.Widget, OwlKind.Face, OwlKind.Panel)) {
            val p = Compiler.compile(liveAppFile(kind, "Chrome", key))
            assertEquals(kind, p.kind)
            assertEquals("Chrome", p.name)
            assertTrue(p.liveApp)
            if (kind != OwlKind.Panel) assertEquals(0.0, p.padding, 0.0)
            assertEquals(listOf("runs com.android.chrome inside it"), p.commands)
        }
    }

    @Test fun aPanelLeavesTheSearchKeyboardDown() {
        assertEquals(false, Compiler.compile(liveAppFile(OwlKind.Panel, "Chrome", key)).keyboard)
    }

    @Test fun anAppsNameCantBreakTheFile() {
        for (name in listOf("Say \"hi\"", "a\\b", "${'$'}{time}", "two\nlines", "日本語")) {
            assertTrue(name, Compiler.compile(liveAppFile(OwlKind.Widget, name, key)).liveApp)
        }
        assertEquals("日本語", Compiler.compile(liveAppFile(OwlKind.Widget, "日本語", key)).name)
    }

    @Test fun theAppInABoxGetsBiggerAndSmaller() {
        val file = liveAppFile(OwlKind.Widget, "Chrome", key)
        val bigger = zoomedLiveApp(file, up = true)!!
        assertTrue(bigger, "zoom: 1.15" in bigger)
        Compiler.compile(bigger)
        assertEquals(file, zoomedLiveApp(bigger, up = false))
        var least = file
        repeat(20) { least = zoomedLiveApp(least, up = false) ?: least }
        assertTrue(least, "zoom: 0.4" in least)
        assertEquals(null, zoomedLiveApp(least, up = false))
        assertEquals(null, zoomedLiveApp("widget { Text { text: 1 } }", up = true))
    }

    @Test fun anAppsPanelIsMadeOnce() {
        assertEquals("live-panel-com.android.chrome.owl", liveAppPanelName(key))
    }
}
