package dev.omalauncher.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLinkTest {
    @Test fun anAppThatOpenedSaysNothing() {
        assertNull(startRefusal("Starting: Intent { act=android.intent.action.VIEW dat=https://a.b/Error pkg=c }\nStatus: ok\nComplete\n"))
        assertNull(startRefusal("Warning: Activity not started, its current task has been brought to the front"))
    }

    @Test fun anAppThatDidntSaysWhy() {
        assertEquals(
            "Error: Activity not started, unable to resolve Intent",
            startRefusal("Starting: Intent { act=android.intent.action.VIEW }\n  Error: Activity not started, unable to resolve Intent\n"),
        )
        assertEquals("java.lang.SecurityException: Permission Denial", startRefusal("java.lang.SecurityException: Permission Denial"))
    }
}
