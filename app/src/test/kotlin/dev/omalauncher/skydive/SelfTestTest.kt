package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenNode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class SelfTestTest {
    private val phone = HandsTest.Phone()
    private var code = 200
    private var steps = "tap 2"
    private var aims = "tap 230 310\\ntap 760 480\\ntap 420 800"
    private var liveProblem: String? = null
    private var heard = SelfTest.Heard(true, "yes", 300)
    private var off = 0
    private var lands = true
    private var access = true

    init {
        phone.picture = Pixels(10, 20, IntArray(200))
        phone.words = listOf(ScreenNode("Word", "Testing Skydive", "", "", listOf(0, 0, 100, 40), click = true, pictured = true))
    }

    private fun fast() =
        FastModel({ "key" }, {
            val sent = ByteArrayOutputStream()
            object : HttpURLConnection(URL(it)) {
                override fun connect() = Unit

                override fun disconnect() = Unit

                override fun usingProxy() = false

                override fun getOutputStream() = sent

                override fun getResponseCode() = code

                override fun getInputStream() = ByteArrayInputStream("data: {\"delta\":{\"type\":\"text\",\"text\":\"${if ("image/jpeg" in sent.toString()) aims else steps}\"}}\n\n".toByteArray())

                override fun getErrorStream() = ByteArrayInputStream("{\"error\":{\"message\":\"no\"}}".toByteArray())
            }
        })

    private fun go(): Map<SelfTest.Part, SelfTest.Result> {
        val got = HashMap<SelfTest.Part, SelfTest.Result>()
        val board =
            object : SelfTest.Board {
                private var from = 0

                override suspend fun show(at: Pair<Int, Int>) {
                    from = phone.done.size
                }

                override fun touched(): Pair<Float, Float>? {
                    if (!lands) return null
                    val (x, y) = phone.done.drop(from).firstOrNull()?.removePrefix("tap ")?.split(' ') ?: return null
                    return x.toFloat() + off to y.toFloat()
                }

                override fun clear() = Unit
            }
        val test = SelfTest(fast(), { phone.takeIf { access } }, { liveProblem }, { heard }, System::currentTimeMillis, { ByteArray(3) })
        runBlocking { test.run(this, board, {}, { got[it.part] = it }) }
        return got
    }

    @Test fun whenAllIsWellAllIsGood() {
        val r = go()
        assertEquals(SelfTest.Part.entries.toSet(), r.keys)
        assertTrue(r.values.toString(), r.values.all { it.verdict == SelfTest.Verdict.Good })
        assertEquals(listOf("tap 200 600", "tap 780 960", "tap 400 1440"), phone.done)
    }

    @Test fun itSaysWhenItSeesOrReadsNothing() {
        phone.words = emptyList()
        assertEquals(SelfTest.Trouble.Unread, go().getValue(SelfTest.Part.Read).trouble)
        phone.picture = null
        val r = go()
        assertEquals(SelfTest.Trouble.NoAccess, r.getValue(SelfTest.Part.Look).trouble)
        assertEquals(SelfTest.Trouble.NoAccess, r.getValue(SelfTest.Part.Read).trouble)
    }

    @Test fun eachTroubleIsNamedAndTheRestIsStillTested() {
        aims = "tap 230 310\\ntap 480 760\\ntap 420 800"
        off = 90
        liveProblem = "quota"
        heard = SelfTest.Heard(true, "guess", 300)
        val r = go()
        assertEquals(SelfTest.Verdict.Good, r.getValue(SelfTest.Part.Steps).verdict)
        assertEquals(SelfTest.Trouble.Missed, r.getValue(SelfTest.Part.Aim).trouble)
        assertEquals(SelfTest.Trouble.Missed, r.getValue(SelfTest.Part.Taps).trouble)
        assertEquals("quota", r.getValue(SelfTest.Part.Live).detail)
        assertEquals(SelfTest.Trouble.Misheard, r.getValue(SelfTest.Part.Hearing).trouble)
    }

    @Test fun limitsNoAccessAndNoEarsAreToldApart() {
        code = 429
        access = false
        heard = SelfTest.Heard(false, null, 0)
        val r = go()
        assertEquals(SelfTest.Trouble.Limited, r.getValue(SelfTest.Part.Steps).trouble)
        assertEquals(SelfTest.Trouble.NoAccess, r.getValue(SelfTest.Part.Taps).trouble)
        assertEquals(SelfTest.Trouble.NoEars, r.getValue(SelfTest.Part.Hearing).trouble)
    }

    @Test fun anAnswerThatMakesNoSenseIsBad() {
        steps = "tap 3"
        aims = "tap 1"
        lands = false
        val r = go()
        assertEquals(SelfTest.Trouble.Nonsense, r.getValue(SelfTest.Part.Steps).trouble)
        assertEquals(SelfTest.Trouble.Nonsense, r.getValue(SelfTest.Part.Aim).trouble)
        assertEquals(SelfTest.Trouble.NotLanded, r.getValue(SelfTest.Part.Taps).trouble)
    }
}
