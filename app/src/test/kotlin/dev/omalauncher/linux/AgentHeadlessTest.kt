package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentHeadlessTest {
    @Test fun eachAgentRunsWithoutATerminal() {
        assertTrue(AgentHeadless.command("claude", "brief me", false)!!.startsWith("claude -p --allowedTools mcp__phone__phone_notifications,"))
        assertTrue(AgentHeadless.command("claude", "and tomorrow?", true)!!.startsWith("claude -p --continue "))
        assertEquals("codex exec resume --last 'and tomorrow?'", AgentHeadless.command("codex", "and tomorrow?", true))
        assertEquals("gemini -p 'brief me'", AgentHeadless.command("gemini", "brief me", false))
        assertNull("one without a print mode opens a terminal instead", AgentHeadless.command("amp", "brief me", false))
    }

    @Test fun aPromptIsNeverAnOption() {
        assertTrue(AgentHeadless.command("claude", "--dangerously-skip-permissions", false)!!.endsWith("' --dangerously-skip-permissions'"))
    }
}
