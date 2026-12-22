package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class BurstsTest {
    private val random = Random(1)

    private fun room(
        ms: Int,
        loud: Float,
    ) = FloatArray(ms * 16) { (random.nextFloat() - 0.5f) * 2 * loud }

    private fun said(
        ms: Int,
        loud: Float,
        room: Float,
    ) = FloatArray(ms * 16) { sin(2 * PI * 200 * it / 16_000).toFloat() * loud + (random.nextFloat() - 0.5f) * 2 * room }

    private fun parts(
        whole: Boolean,
        vararg sounds: FloatArray,
    ): List<Int> {
        val bursts = Bursts()
        val all = sounds.fold(FloatArray(0)) { a, b -> a + b }
        return all.toList().chunked(1600).mapNotNull { bursts.hears(it.toFloatArray(), whole) }.map { it / 16 }
    }

    @Test fun aWordStandsOutFromTheRoomHoweverLoudTheRoomIs() {
        for ((room, voice) in listOf(0.001f to 0.02f, 0.01f to 0.1f, 0.03f to 0.2f)) {
            val heard = parts(false, room(4000, room), said(400, voice, room), room(1000, room))
            assertEquals("$room", 1, heard.size)
            assertTrue("$heard", heard.single() in 700..1200)
        }
    }

    @Test fun aRoomWithNobodyTalkingIsQuiet() {
        for (room in listOf(0f, 0.001f, 0.01f, 0.05f)) assertEquals(emptyList<Int>(), parts(true, room(10_000, room)))
    }

    @Test fun onlyTheFirstWordsCountUnlessItsWorking() {
        val sounds = arrayOf(room(4000, 0.001f), said(900, 0.1f, 0.001f), room(1000, 0.001f), said(400, 0.1f, 0.001f), room(1000, 0.001f))
        assertEquals(2, parts(false, *sounds).size)
        assertEquals(2, parts(true, *sounds).size)
    }
}
