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

    @Test fun theAppIsNamedInTheFile() {
        assertTrue(error(file("widget", "LiveApp { }")).contains("a LiveApp needs an app"))
        assertTrue(error(file("widget", "state x = \"com.a.b\"\n LiveApp { app: x }")).contains("written out in the file"))
        assertTrue(error(file("widget", "LiveApp { app: \"\" }")).contains("a LiveApp needs an app"))
        assertTrue(error(file("widget", chrome, level = 35)).contains("LiveApp needs owl 36"))
    }
}
