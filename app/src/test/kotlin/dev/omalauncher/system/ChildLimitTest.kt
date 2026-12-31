package dev.omalauncher.system

import dev.omalauncher.system.ChildLimit.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildLimitTest {
    private var setting: String? = null
    private var flag: String? = null
    private var allowed = true
    private var sticks = true
    private val told = ArrayList<String>()
    private var now = 1_000_000L

    private val phone =
        object : ChildLimit.Phone {
            override val sdk get() = level

            override var undoTo: String? = null

            override fun setting() = setting

            override fun flag() = flag

            override fun mayWrite() = allowed

            override fun write(value: String?) {
                if (!allowed) throw SecurityException("not granted")
                if (sticks) setting = value
            }
        }
    private var level = 36
    private val limit by lazy { ChildLimit(phone, { now }) { told += it } }

    @Test fun theSettingDecidesAndThenTheFlag() {
        assertEquals(State.On, limit.read())
        flag = "false"
        assertEquals(State.Lifted, limit.read())
        flag = "true"
        assertEquals(State.On, limit.read())
        setting = "false"
        assertEquals(State.Lifted, limit.read())
        setting = "true"
        flag = "false"
        assertEquals("a set setting wins over the flag", State.On, limit.read())
        for (odd in listOf("", "0", "no", "FALSE ")) {
            setting = odd
            flag = null
            assertEquals(odd, if (odd.trim().equals("false", ignoreCase = true)) State.Lifted else State.On, limit.read())
        }
    }

    @Test fun androidBefore12HasNone() {
        level = 30
        assertEquals(State.None, limit.read())
        assertFalse(limit.canLift)
    }

    @Test fun oneTapLiftsItAndUndoPutsBackWhatWasThere() {
        assertTrue(limit.canLift)
        assertFalse(limit.canUndo)
        assertTrue(limit.lift())
        assertEquals("false", setting)
        assertEquals(State.Lifted, limit.read())
        assertTrue(limit.canUndo)
        assertTrue(limit.undo())
        assertNull(setting)
        assertEquals(State.On, limit.read())
        assertFalse(limit.canUndo)
        setting = "true"
        assertTrue(limit.lift())
        assertTrue(limit.undo())
        assertEquals("true", setting)
    }

    @Test fun itSaysSoWhenItDidntWork() {
        sticks = false
        assertFalse(limit.lift())
        assertFalse(limit.canUndo)
        allowed = false
        assertFalse(limit.canLift)
        assertFalse(limit.lift())
        assertFalse(limit.undo())
    }

    @Test fun android12ItselfHasTheLimitButNoSwitch() {
        level = 31
        assertEquals(State.On, limit.read())
        assertFalse(limit.canLift)
    }

    @Test fun aKilledAgentPointsAtTheLimitOnlyWhileItsOn() {
        limit.ended("Claude Code", 0)
        limit.ended("Claude Code", 1)
        limit.ended("Claude Code", 143)
        assertTrue(told.isEmpty())
        limit.ended("Claude Code", 137)
        assertEquals(listOf("Claude Code"), told)
        assertEquals("Claude Code", limit.last?.what)
        limit.ended("Codex", 137)
        assertEquals("not again right away", listOf("Claude Code"), told)
        assertEquals("Codex", limit.last?.what)
        now += 11 * 60_000
        limit.ended("Codex", 137)
        assertEquals(listOf("Claude Code", "Codex"), told)
        setting = "false"
        now += 11 * 60_000
        limit.ended("foot", 137)
        assertEquals(2, told.size)
        assertEquals("Codex", limit.last?.what)
    }

    @Test fun whatWeKilledOurselvesIsntAndroid() {
        limit.expected = { true }
        limit.ended("Claude Code", 137)
        assertTrue(told.isEmpty())
    }
}
