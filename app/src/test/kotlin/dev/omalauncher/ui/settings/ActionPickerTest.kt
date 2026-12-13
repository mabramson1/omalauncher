package dev.omalauncher.ui.settings

import dev.omalauncher.ui.home.HomeSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionPickerTest {
    @Test fun readsWhatItWrites() {
        for (a in listOf("agent: brief me", "ask: what's next", "notify: call mom", "app:com.android.chrome", "drawer", "voice", "lock", "run: htop", "clock.owl")) {
            val kind = ActionKind.of(a)
            assertEquals(a, ActionKind.write(kind, ActionKind.text(a)))
            assertNull(a, HomeSchedule.actionProblem(a))
        }
        assertEquals(ActionKind.Custom, ActionKind.of("run: htop"))
        assertEquals(ActionKind.Background, ActionKind.of("agent:brief me"))
        assertEquals("brief me", ActionKind.text("agent:brief me"))
    }

    @Test fun anEmptyPromptIsNoAction() {
        assertEquals("", ActionKind.write(ActionKind.Background, "  "))
        assertEquals("", ActionKind.write(ActionKind.App, ""))
        assertEquals("agent: x", ActionKind.write(ActionKind.Background, " x "))
    }
}
