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

    private val file = liveAppFile(OwlKind.Widget, "Chrome", key)

    @Test fun theAppInABoxGetsBiggerAndSmaller() {
        assertEquals(1.15, steppedZoom(1.0, up = true)!!, 0.0)
        assertEquals(1.0, steppedZoom(1.15, up = false)!!, 0.0)
        assertEquals(null, steppedZoom(0.4, up = false))
        assertEquals(null, steppedZoom(2.0, up = true))
        val bigger = liveAppWith(file, "zoom", "1.15")!!
        assertEquals("1.15", liveAppValue(bigger, "zoom"))
        assertEquals(file, liveAppWith(bigger, "zoom", "1"))
    }

    @Test fun aChangeKeepsTheRestOfTheFileAndCompiles() {
        var changed = file
        for ((name, value) in listOf("trimTop" to "0.1", "trimBottom" to "0.05", "look" to "\"gray\"", "link" to "\"https://a.b/zoom:2?x=1;y\"", "zoom" to "0.7")) {
            changed = liveAppWith(changed, name, value)!!
        }
        val p = Compiler.compile(changed)
        assertEquals(listOf("runs com.android.chrome inside it, starting at https://a.b/zoom:2?x=1;y"), p.commands)
        assertEquals("0.7", liveAppValue(changed, "zoom"))
        assertEquals("https://a.b/zoom:2?x=1;y", liveAppValue(changed, "link"))
        assertEquals("gray", liveAppValue(changed, "look"))
        assertEquals(null, liveAppValue(changed, "trimLeft"))
        val undone = listOf("trimTop", "trimBottom", "look", "link").fold(changed) { f, name -> liveAppWith(f, name, null)!! }
        assertEquals(liveAppWith(file, "zoom", "0.7")!!.replace("owl: 36", "owl: 37"), undone)
        assertEquals(null, liveAppWith("widget { Text { text: 1 } }", "zoom", "1"))
    }

    @Test fun aFileThatNeedsMoreSaysSo() {
        assertTrue("owl: 36" in liveAppWith(file, "zoom", "0.7")!!)
        assertTrue("owl: 37" in liveAppWith(file, "trimTop", "0.1")!!)
        assertTrue("owl: 40" in liveAppWith(file.replace("owl: 36", "owl: 40"), "trimTop", "0.1")!!)
    }

    @Test fun aSideIsTrimmedStepByStep() {
        val once = steppedTrim(file, "trimTop", up = true)!!
        assertEquals("0.05", liveAppValue(once, "trimTop"))
        val twice = steppedTrim(once, "trimTop", up = true)!!
        assertEquals("0.1", liveAppValue(twice, "trimTop"))
        assertEquals(null, liveAppValue(steppedTrim(once, "trimTop", up = false)!!, "trimTop"))
        assertEquals(null, steppedTrim(file, "trimTop", up = false))
    }

    @Test fun twoSidesNeverTrimTheWholeAppAway() {
        val most = liveAppWith(liveAppWith(file, "trimTop", "0.5")!!, "trimBottom", "0.15")!!
        val full = steppedTrim(most, "trimBottom", up = true)!!
        assertEquals("0.2", liveAppValue(full, "trimBottom"))
        assertEquals(null, steppedTrim(full, "trimBottom", up = true))
        assertEquals(null, steppedTrim(full, "trimTop", up = true))
        assertEquals("0.05", liveAppValue(steppedTrim(full, "trimLeft", up = true)!!, "trimLeft"))
    }

    @Test fun aTypedLinkIsMadeSafeToWriteDown() {
        assertEquals("https://nejm.org/toc", cleanLink(" nejm.org/toc "))
        assertEquals("https://a.b/%7Bx%7D%22%5C%20y", cleanLink("https://a.b/{x}\"\\ y"))
        assertEquals("spotify:playlist:1", cleanLink("spotify:playlist:1"))
        for (bad in listOf("", "  ", "hello", "javascript:alert(1)", "file:///a", "intent://a", "Content://a")) assertEquals(bad, null, cleanLink(bad))
    }

    @Test fun anAppsPanelIsMadeOnce() {
        assertEquals("live-panel-com.android.chrome.owl", liveAppPanelName(key))
    }

    @Test fun aNewBoxTakesTheCropPickedInSettings() {
        val cropped = liveAppFile(OwlKind.Widget, "Chrome", key, trimTop = 0.1, trimBottom = 0.05)
        assertTrue(Compiler.compile(cropped).liveApp)
        assertEquals("0.1", liveAppValue(cropped, "trimTop"))
        assertEquals("0.05", liveAppValue(cropped, "trimBottom"))
        assertEquals(file, liveAppFile(OwlKind.Widget, "Chrome", key, trimTop = 0.0, trimBottom = 0.0))
    }
}
