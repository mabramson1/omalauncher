package dev.omalauncher.page

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrimTest {
    @Test fun nothingTrimmedIsTheBoxItself() {
        assertEquals(1000 to 2000, Trim().whole(1000, 2000))
        assertEquals(0 to 0, Trim().hidden(1000, 2000))
    }

    @Test fun theAppIsMadeLargerSoWhatIsLeftFillsTheBox() {
        val trim = Trim(top = 0.1, bottom = 0.1, left = 0.2)
        assertEquals(1250 to 2500, trim.whole(1000, 2000))
        assertEquals(250 to 250, trim.hidden(1250, 2500))
    }

    @Test fun aBoxAlwaysShowsSomeOfTheApp() {
        assertEquals(Trim(top = 0.35, bottom = 0.35), Trim(top = 0.7, bottom = 0.7).within())
        assertEquals(Trim(left = 0.7), Trim(left = 5.0).within())
        assertEquals(Trim(), Trim(top = -1.0, left = Double.NaN).within())
        assertEquals(Trim(top = 0.2, bottom = 0.1), Trim(top = 0.2, bottom = 0.1).within())
    }
}

class ShrunkTest {
    private val phone = 1080 * 2340

    @Test fun anAppNoBiggerThanTheScreenIsDrawnInFull() {
        assertEquals(1f, shrunk(1080, 2340, phone), 0f)
        assertEquals(1f, shrunk(400, 300, phone), 0f)
    }

    @Test fun aMuchLargerOneIsDrawnSmallerInTheSameShape() {
        assertEquals(0.5f, shrunk(2160, 4680, phone), 0.001f)
    }
}

class LookTest {
    private val dark = 0xFF102030.toInt()
    private val light = 0xFFF0E0D0.toInt()

    private fun paint(
        matrix: FloatArray,
        r: Float,
        g: Float,
        b: Float,
    ) = FloatArray(3) { row -> matrix[row * 5] * r + matrix[row * 5 + 1] * g + matrix[row * 5 + 2] * b + matrix[row * 5 + 4] }

    @Test fun anAppKeepsItsColorsUnlessAsked() {
        assertNull(lookMatrix(null, dark, light))
        assertNull(lookMatrix("sepia", dark, light))
    }

    @Test fun grayHasNoColor() {
        val (r, g, b) = paint(lookMatrix("gray", dark, light)!!, 255f, 0f, 0f).toList()
        assertEquals(r, g, 0.01f)
        assertEquals(g, b, 0.01f)
        assertArrayEquals(floatArrayOf(255f, 255f, 255f), paint(lookMatrix("gray", dark, light)!!, 255f, 255f, 255f), 0.5f)
    }

    @Test fun theThemeRunsFromItsBackgroundToItsText() {
        val theme = lookMatrix("theme", dark, light)!!
        assertArrayEquals(floatArrayOf(16f, 32f, 48f), paint(theme, 0f, 0f, 0f), 0.5f)
        assertArrayEquals(floatArrayOf(240f, 224f, 208f), paint(theme, 255f, 255f, 255f), 0.5f)
        val inverted = lookMatrix("inverted", dark, light)!!
        assertArrayEquals(floatArrayOf(16f, 32f, 48f), paint(inverted, 255f, 255f, 255f), 0.5f)
    }

    @Test fun aWeakerTintLetsTheAppsOwnColorsThrough() {
        fun red(matrix: FloatArray) = matrix[0] * 200 + matrix[1] * 100 + matrix[2] * 50 + matrix[4]
        val full = lookMatrix("gray", 0, 0, 1.0)!!
        assertArrayEquals(lookMatrix("gray", 0, 0)!!, full, 0f)
        assertEquals((red(full) + 200f) / 2, red(lookMatrix("gray", 0, 0, 0.5)!!), 0.01f)
        assertEquals(null, lookMatrix(null, 0, 0, 0.5))
    }
}
