package dev.omalauncher.widgets

import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.OwlKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskButtonFileTest {
    @Test fun aButtonKeepsTheTasksExactName() {
        for (name in listOf("Order my usual coffee", "Say \"hi\"", "a\\b", "${'$'}{time} ${'$'}5", "it's 100% `on`", "日本語")) {
            val p = Compiler.compile(taskButtonFile(name))
            assertEquals(OwlKind.Widget, p.kind)
            assertEquals(name, p.name)
        }
    }

    @Test fun eachTaskHasOneFile() {
        assertEquals(taskButtonName("Order my usual coffee"), taskButtonName("order my usual  coffee "))
        assertNotEquals(taskButtonName("Order my usual coffee"), taskButtonName("Order my usual tea"))
        assertNotEquals(taskButtonName("コーヒー"), taskButtonName("お茶"))
        assertTrue(taskButtonName("a/b: c.d").matches(Regex("[a-z0-9-]+\\.owl")))
    }

    @Test fun theBackgroundScreensBoxCompiles() {
        val p = Compiler.compile(backgroundScreenFile())
        assertEquals(OwlKind.Widget, p.kind)
        assertTrue(p.liveApp)
    }
}
