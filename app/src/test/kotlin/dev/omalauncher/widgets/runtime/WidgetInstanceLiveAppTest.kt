package dev.omalauncher.widgets.runtime

import androidx.compose.ui.geometry.Rect
import dev.omalauncher.linux.ShellResult
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.render.EmbeddedBrowser
import dev.omalauncher.widgets.render.EmbeddedTerminal
import dev.omalauncher.widgets.render.TileApp
import kotlinx.coroutines.flow.Flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WidgetInstanceLiveAppTest {
    private class Fake(
        val app: String,
    ) : TileApp {
        var closed = false
        override val bounds = Rect.Zero
        override val canGoBack = true

        override fun back() = Unit

        override fun clearFocus() = Unit

        override fun close() {
            closed = true
        }
    }

    private class Apps : Services {
        val made = ArrayList<Fake>()

        override fun liveApp(
            app: String,
            keyboardInside: Boolean,
        ): TileApp = Fake("$app $keyboardInside").also { made += it }

        override fun browser(
            url: String?,
            js: Boolean,
            zoom: Double,
        ): EmbeddedBrowser = error("no browser")

        override suspend fun cmd(
            command: String,
            timeoutSeconds: Int,
        ): ShellResult = error("no shell")

        override suspend fun http(
            url: String,
            headers: Map<String, String>,
            timeoutSeconds: Int,
            body: ByteArray?,
            method: String,
            pin: String?,
        ): ShellResult = error("no http")

        override fun run(
            command: String,
            done: (ShellResult?) -> Unit,
        ) = error("no run")

        override suspend fun stream(
            command: String,
            onLine: suspend (String) -> Unit,
        ) = error("no stream")

        override suspend fun android(name: String): Value = error("no android")

        override fun act(
            name: String,
            args: List<Value>,
            done: () -> Unit,
        ) = error("no act")

        override fun guestFile(path: String): File = error("no guest")

        override fun fileUpdates(path: String): Flow<String> = error("no files")

        override fun terminal(
            command: String?,
            fontSize: Double?,
        ): EmbeddedTerminal = error("no terminal")
    }

    private fun instance(
        kind: String,
        apps: Apps,
    ) = WidgetInstance(Compiler.compile("$kind {\n meta { owl: 36 }\n LiveApp { app: \"com.a.b\" }\n}"), apps, { error(it) })

    @Test fun aNodeKeepsItsAppUntilTheWidgetStops() {
        val apps = Apps()
        val w = instance("widget", apps)
        val node = Any()
        val app = w.liveApp(node, "com.a.b")
        assertSame(app, w.liveApp(node, "com.a.b"))
        assertTrue(w.owns(app))
        assertFalse(w.owns(Fake("other")))
        w.stop()
        assertTrue(apps.made.single().closed)
    }

    @Test fun onlyATileTypesWithThePhonesKeyboard() {
        val apps = Apps()
        for (kind in listOf("widget", "face", "panel")) instance(kind, apps).liveApp(Any(), "com.a.b")
        assertEquals(listOf("com.a.b false", "com.a.b true", "com.a.b true"), apps.made.map { it.app })
    }
}
