package dev.omalauncher.system

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeKeysTest {
    private val said = ArrayList<String>()
    private val waiting = ArrayList<Pair<Long, () -> Unit>>()
    private var now = 0L

    private val keys =
        VolumeKeys(
            later = { ms, run ->
                val due = now + ms to run
                waiting += due
                val drop: () -> Unit = { waiting.remove(due) }
                drop
            },
            lower = { said += "lower" },
            stop = { said += "stop" },
            talk = { said += if (it) "talk" else "quiet" },
        )

    private fun pass(ms: Long) {
        now += ms
        while (true) {
            val due = waiting.filter { it.first <= now }.minByOrNull { it.first } ?: return
            waiting.remove(due)
            due.second()
        }
    }

    private fun press(ms: Long = 80) {
        keys.down()
        pass(ms)
        keys.up()
    }

    @Test fun oncePressedItTurnsTheSoundDown() {
        press()
        assertEquals(emptyList<String>(), said)
        pass(400)
        assertEquals(listOf("lower"), said)
    }

    @Test fun twiceInARowStopsAndLeavesTheSoundAlone() {
        press()
        pass(150)
        press()
        pass(1_000)
        assertEquals(listOf("stop"), said)
    }

    @Test fun twoSlowPressesAreTwoStepsDown() {
        press()
        pass(500)
        press()
        pass(500)
        assertEquals(listOf("lower", "lower"), said)
    }

    @Test fun aThirdQuickPressDoesNotStopAgain() {
        press()
        pass(100)
        press()
        pass(100)
        press()
        pass(500)
        assertEquals(listOf("stop", "lower"), said)
    }

    @Test fun heldDownItListensUntilLetGo() {
        keys.down()
        pass(200)
        keys.down()
        pass(400)
        assertEquals(listOf("talk"), said)
        pass(3_000)
        keys.up()
        pass(1_000)
        assertEquals(listOf("talk", "quiet"), said)
    }

    @Test fun pressedThenHeldStops() {
        press()
        pass(100)
        keys.down()
        pass(2_000)
        keys.up()
        pass(500)
        assertEquals(listOf("stop"), said)
    }

    @Test fun letGoWhenItEndsMidway() {
        keys.down()
        pass(600)
        keys.reset()
        pass(1_000)
        assertEquals(listOf("talk", "quiet"), said)
        press()
        keys.reset()
        pass(1_000)
        assertEquals(listOf("talk", "quiet"), said)
    }
}
