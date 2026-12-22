package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

class VoicePrintTest {
    private val hey = listOf(500 to 1_800, 400 to 2_200, 450 to 900, 350 to 700, 700 to 1_200)
    private val other = listOf(300 to 2_600, 800 to 1_300, 600 to 1_000, 300 to 2_300, 500 to 1_500)

    private fun said(
        sounds: List<Pair<Int, Int>>,
        slower: Double,
        seed: Long,
        loud: Float = 0.1f,
    ): FloatArray {
        val noise = Random(seed)
        val each = (VoicePrint.RATE * 0.12 * slower).toInt()
        val quiet = VoicePrint.RATE * 7 / 10
        val pitch = 110 + seed % 5
        return FloatArray(quiet * 2 + each * sounds.size) { i ->
            val at = i - quiet
            val hiss = noise.nextGaussian().toFloat() * 0.0005f
            if (at !in 0 until each * sounds.size) return@FloatArray hiss
            val (a, b) = sounds[at / each]
            var v = 0.0
            var h = pitch.toDouble()
            while (h < 4_000) {
                val near = 1 / (1 + ((h - a) / 90) * ((h - a) / 90)) + 0.6 / (1 + ((h - b) / 120) * ((h - b) / 120))
                v += near * sin(2 * PI * h * i / VoicePrint.RATE)
                h += pitch
            }
            (v / 3).toFloat() * loud + hiss
        }
    }

    private fun take(samples: FloatArray) =
        VoicePrint.Sound().run {
            add(samples)
            take()
        }

    private fun nearest(
        print: VoicePrint,
        samples: FloatArray,
    ): Float {
        val matcher = VoicePrint.Matcher(print)
        return (0..samples.size - 1_600 step 1_600).mapNotNull {
            matcher.hears(samples.copyOfRange(it, it + 1_600))
            matcher.nearest()
        }.min()
    }

    private val print = VoicePrint(listOf(1.0, 1.1, 0.9, 1.05, 0.95).mapIndexed { i, slower -> take(said(hey, slower, i + 1L))!! }, listOf("pay oma"), floatArrayOf(0.6f, 0.8f))

    @Test fun knowsTheSameWordsFasterAndQuieter() {
        assertTrue(nearest(print, said(hey, 1.15, 9)) <= print.close)
        assertTrue(nearest(print, said(hey, 0.85, 10, loud = 0.02f)) <= print.close)
    }

    @Test fun otherWordsAreFurtherAway() {
        assertTrue(nearest(print, said(other, 1.0, 11)) > print.close)
        assertTrue(nearest(print, said(hey.reversed(), 1.0, 12)) > print.close)
    }

    @Test fun silenceIsNoTake() {
        assertNull(take(FloatArray(VoicePrint.RATE)))
    }

    @Test fun savedAndReadBack() {
        val file = File.createTempFile("print", ".bin")
        print.save(file)
        val back = VoicePrint.load(file)
        assertNotNull(back)
        assertEquals(print.takes.map { it.size }, back!!.takes.map { it.size })
        assertEquals(print.spread, back.spread, 1e-6f)
        assertEquals(listOf("pay oma"), back.heardAs)
        assertEquals(1f, SpeakerCheck.alike(print.voice!!, back.voice!!), 1e-6f)
        file.writeText("not a print")
        assertNull(VoicePrint.load(file))
        file.delete()
    }

    @Test fun oneTaughtBeforeVoicesWereToldApartStillWorks() {
        val file = File.createTempFile("print", ".bin")
        java.io.DataOutputStream(file.outputStream()).use { out ->
            out.writeInt(1)
            out.writeInt(1)
            out.writeInt(2)
            repeat(2 * 38) { out.writeFloat(0.1f) }
            out.writeInt(1)
            out.writeUTF("pay oma")
        }
        val back = VoicePrint.load(file)!!
        assertEquals(listOf("pay oma"), back.heardAs)
        assertNull(back.voice)
        file.delete()
    }

    @Test fun voicesAreComparedByDirection() {
        val me = SpeakerCheck.together(listOf(floatArrayOf(1f, 0f), floatArrayOf(0.8f, 0.6f)))!!
        assertTrue(SpeakerCheck.alike(me, floatArrayOf(1f, 0f)) > 0.9f)
        assertTrue(SpeakerCheck.alike(me, floatArrayOf(-0.6f, 0.8f)) < SpeakerCheck.SAME)
        assertEquals(0.1f, SpeakerCheck.leveled(floatArrayOf(0.5f, -0.2f)).max(), 1e-6f)
    }

    @Test fun aLessonCutsOutEachTime() {
        val takes = WakeLesson.Takes()
        val day = said(hey, 1.0, 1) + said(hey, 1.0, 2) + FloatArray(VoicePrint.RATE / 2) + said(hey, 1.0, 3)
        val cut = (0..day.size - 1_600 step 1_600).mapNotNull { takes.add(day.copyOfRange(it, it + 1_600)) }
        assertEquals(3, cut.size)
        cut.forEach { assertNotNull(take(it)) }
    }
}
