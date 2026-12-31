package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAppTest {
    private val chrome = "LiveApp { app: \"a:com.android.chrome/.Main\" }"

    private fun file(
        kind: String,
        body: String,
        level: Int = 36,
    ) = "$kind {\n meta { owl: $level }\n $body\n}"

    private fun error(source: String): String =
        try {
            Compiler.compile(source)
            throw AssertionError("compiled: $source")
        } catch (e: CompileError) {
            Source(source).format(e)
        }

    @Test fun anAppGoesOnATileAFaceOrAPanel() {
        for (kind in listOf("widget", "face", "panel")) {
            val p = Compiler.compile(file(kind, chrome))
            assertTrue(kind, p.liveApp)
            assertFalse(kind, p.needsLinux)
            assertEquals(kind, listOf("runs com.android.chrome inside it"), p.commands)
        }
        assertFalse(Compiler.compile(file("widget", "Text { text: 1 }")).liveApp)
    }

    @Test fun theDocsPanelCompiles() {
        assertTrue(Compiler.compile("panel { meta { owl: 36 }; keyboard: false; LiveApp { app: \"com.google.android.apps.maps\"; fill: true } }").liveApp)
    }

    @Test fun anAppGoesNowhereElse() {
        val where = "a LiveApp goes on a widget's tile, a face or a panel"
        assertTrue(error(file("app", chrome)).contains(where))
        assertTrue(error(file("widget", "Text { text: 1 }\n screen { $chrome }")).contains(where))
        assertTrue(error(file("wallpaper", chrome)).contains("LiveApp"))
    }

    @Test fun anAppIsWrittenOutOnce() {
        val once = "a LiveApp can't go inside a for or a component"
        assertTrue(error(file("widget", "state xs = [1, 2]\n Column {\n for x in xs { $chrome }\n }")).contains(once))
        assertTrue(error(file("widget", "component A() { $chrome }\n A { }")).contains(once))
        val three = listOf("a", "b", "c").joinToString("\n") { "LiveApp { app: \"com.$it.x\" }" }
        assertTrue(error(file("widget", "Column {\n $three\n }")).contains("room for 2 LiveApps"))
        assertTrue(error(file("widget", "Column {\n $chrome\n $chrome\n }")).contains("can only be in one place"))
    }

    private fun dressed(
        more: String,
        level: Int = 37,
    ) = file("widget", "LiveApp { app: \"com.a.b\"; $more }", level)

    @Test fun anAppIsTrimmedDressedAndStartedOnALink() {
        for (more in listOf("trimTop: 0.1; trimRight: 0.1; trimBottom: 0.1; trimLeft: 0.1", "look: \"gray\"", "link: \"https://a.b/c\"")) {
            Compiler.compile(dressed(more))
            assertTrue(more, error(dressed(more, level = 36)).contains("needs owl 37"))
        }
        assertEquals(listOf("runs com.a.b inside it, starting at https://a.b/c"), Compiler.compile(dressed("link: \"https://a.b/c\"")).commands)
        assertEquals(listOf("runs com.a.b inside it, starting at spotify:playlist:1"), Compiler.compile(dressed("link: \"spotify:playlist:1\"")).commands)
    }

    @Test fun aLinkIsWrittenOutAndOpensOnlyThatApp() {
        assertTrue(error(file("widget", "state x = \"https://a.b\"\n LiveApp { app: \"com.a.b\"; link: x }", 37)).contains("a LiveApp's link is written out in the file"))
        for (link in listOf("a.b/c", "javascript:alert(1)", "file:///sdcard/x", "content://a/b", "intent://x#Intent;end", "INTENT:x", "")) {
            assertTrue(link, error(dressed("link: \"$link\"")).contains("a LiveApp's link is an address"))
        }
    }

    @Test fun theAppIsNamedInTheFile() {
        assertTrue(error(file("widget", "LiveApp { }")).contains("a LiveApp needs an app"))
        assertTrue(error(file("widget", "state x = \"com.a.b\"\n LiveApp { app: x }")).contains("written out in the file"))
        assertTrue(error(file("widget", "LiveApp { app: \"\" }")).contains("a LiveApp needs an app"))
        assertTrue(error(file("widget", chrome, level = 35)).contains("LiveApp needs owl 36"))
    }

    @Test fun theBackgroundScreenShowsInAFileOfItsOwnLevel() {
        val p = Compiler.compile(file("widget", "LiveApp { app: \"background\"; fill: true }", 37))
        assertTrue(p.liveApp)
        assertEquals(listOf("shows the screen Skydive works on in the background"), p.commands)
        assertTrue(error(file("widget", "LiveApp { app: \"background\" }", 36)).contains("needs owl 37"))
        assertTrue(error(file("widget", "LiveApp { app: \"background\"; link: \"https://a.b\" }", 37)).contains("the background screen has no link"))
    }
}
