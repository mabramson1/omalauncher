package dev.omalauncher.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskNameTest {
    @Test fun whatWasAskedBecomesATaskName() {
        assertEquals("Order my usual from Joe s", taskName("Order my usual from Joe's!"))
        assertEquals("a".repeat(40), taskName("a".repeat(60)))
        assertNull(taskName("?!"))
    }
}
