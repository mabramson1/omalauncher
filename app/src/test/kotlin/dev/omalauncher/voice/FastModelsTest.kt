package dev.omalauncher.voice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FastModelsTest {
    private fun best(vararg offered: String) =
        FastModels.best(offered.map { JSONObject().put("id", it.substringBefore('|')).put("name", it.substringAfter('|', "")) }, "id", "name")?.getString("id")

    @Test fun antigravityAnswersWithHeliumOnMedium() =
        assertEquals(
            "gemini-helium-medium",
            best(
                "gemini-4-neon-xhigh|Gemini Neon (XHigh)",
                "gemini-4-neon-low|Gemini Neon (Low)",
                "gemini-helium-xhigh|Gemini Helium (XHigh)",
                "gemini-helium-high|Gemini Helium (High)",
                "gemini-helium-medium|Gemini Helium (Medium)",
                "gemini-helium-low|Gemini Helium (Low)",
                "gemini-4-hydrogen-low|Gemini Hydrogen (Low)",
                "gemini-3.8-flash-low|Gemini 3.8 Flash (Low)",
                "claude-sonnet-5-5|Claude Sonnet 5.5",
            ),
        )

    @Test fun olderListsStillGiveTheirQuickestModel() {
        assertEquals("gemini-4-helium-medium", best("gemini-4-neon-high", "gemini-4-helium-low", "gemini-4-helium-medium"))
        assertEquals("low only comes last", "gemini-4-hydrogen-high", best("gemini-4-neon-high", "gemini-4-hydrogen-low", "gemini-4-hydrogen-high"))
        assertEquals("gemini-3.5-flash-lite", best("gemini-3.8-flash", "gemini-3.1-flash-lite", "gemini-3.5-flash-lite"))
    }

    @Test fun theNewestOfAFamilyIsTaken() {
        assertEquals("gpt-6-luna", best("gpt-6.3-astra", "gpt-6.1-terra", "gpt-5.6-luna", "gpt-6-luna"))
        assertEquals("claude-haiku-5.5", best("claude-opus-5.6", "claude-haiku-4.5", "claude-haiku-5.5"))
    }

    @Test fun heliumIsTakenWhereverItIsOffered() = assertEquals("gemini-helium-medium", best("composer-2.5", "grok-4.7-build-fast", "claude-haiku-5.5", "gemini-helium-low", "gemini-helium-medium"))

    @Test fun withoutHeliumGrokAndCursorUseTheirOwnQuickModel() {
        assertEquals("grok-4.7-build-fast", best("gpt-6.2-sol-fast", "grok-4.7", "grok-4.7-build-fast"))
        assertEquals("composer-2.5", best("claude-haiku-5.5", "grok-4.7", "composer-2.5", "composer-2.5-fast"))
    }

    @Test fun nothingQuickLeavesTheModelAlone() = assertNull(best("gemini-4-neon-high", "claude-opus-5-6", "gpt-6.3-astra"))
}
