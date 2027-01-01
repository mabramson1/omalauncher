package dev.omalauncher.system

import dev.omalauncher.system.ChildLimit.Lifts
import dev.omalauncher.system.ChildLimit.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildLimitTest {
    private var setting: String? = null
    private var flag: String? = null
    private var stopped = false
    private var now = 1_000_000L
    private val told = ArrayList<String>()

    private fun limit(sdk: Int = 36) = ChildLimit(sdk, { setting }, { flag }, { now }, { stopped }) { told += it }

    @Test fun theSettingDecidesAndThenTheFlag() {
        val limit = limit()
        assertEquals(State.On, limit.read())
        flag = "false"
        assertEquals(State.Lifted, limit.read())
        setting = "true"
        assertEquals(State.On, limit.read())
        setting = "false"
        flag = "true"
        assertEquals(State.Lifted, limit.read())
        setting = ""
        assertEquals(State.On, limit.read())
    }

    @Test fun whereItLiftsDependsOnAndroid() {
        assertEquals(State.None, limit(30).read())
        assertEquals(State.On to Lifts.Nowhere, limit(31).let { it.read() to it.lifts })
        assertEquals(Lifts.FromAComputer, limit(32).lifts)
        assertEquals(Lifts.FromAComputer, limit(33).lifts)
        assertEquals(Lifts.InDeveloperOptions, limit(34).lifts)
    }

    @Test fun onlyAKillWhileTheLimitIsOnPointsAtIt() {
        val limit = limit()
        for (code in listOf(0, 1, 129, 143)) limit.ended("Claude Code", code)
        stopped = true
        limit.ended("Claude Code", 137)
        stopped = false
        setting = "false"
        limit.ended("Claude Code", 137)
        assertTrue(told.isEmpty())
        assertEquals(null, limit.killed)
        setting = null
        limit.ended("Claude Code", 137)
        assertEquals(listOf("Claude Code"), told)
        assertEquals("Claude Code", limit.killed)
    }

    @Test fun manyKillsAtOnceAreToldOnce() {
        val limit = limit()
        limit.ended("Claude Code", 137)
        limit.ended("Codex", 137)
        assertEquals(listOf("Claude Code"), told)
        assertEquals("Codex", limit.killed)
        now += 11 * 60_000
        limit.ended("Codex", 137)
        assertEquals(listOf("Claude Code", "Codex"), told)
    }
}
