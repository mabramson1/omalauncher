package dev.omalauncher.page

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LastLooksTest {
    @get:Rule val folder = TemporaryFolder()

    private var now = 1_700_000_000_000L
    private val looks by lazy { LookFiles(folder.root.resolve("looks"), most = 3) { now } }

    @Test fun anAppsLastPictureComesBackWithItsTime() {
        assertNull(looks.of("com.a"))
        looks.keep("com.a", byteArrayOf(1, 2))
        now += 60_000
        looks.keep("com.a", byteArrayOf(3))
        val look = looks.of("com.a")!!
        assertArrayEquals(byteArrayOf(3), look.jpeg)
        assertEquals(1_700_000_060_000L, look.at)
    }

    @Test fun onlyTheNewestPicturesStay() {
        for (app in listOf("com.a", "com.b", "com.c", "com.d")) {
            looks.keep(app, byteArrayOf(1))
            now += 10_000
        }
        assertNull(looks.of("com.a"))
        assertEquals(1_700_000_010_000L, looks.of("com.b")?.at)
        assertEquals(1_700_000_030_000L, looks.of("com.d")?.at)
    }

    @Test fun aPictureOfOneColorShowsNothing() {
        assertTrue(allOneColor(IntArray(64) { 0xFF000000.toInt() }))
        assertFalse(allOneColor(IntArray(64) { if (it == 40) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }))
        assertTrue(allOneColor(IntArray(0)))
    }

    @Test fun picturesWaitForTheAppToSettle() {
        val paced = LookPace()
        assertEquals(1_500L, paced.drawn(1_000))
        assertNull(paced.drawn(1_100))
        paced.taken(2_500)
        assertEquals(20_000L, paced.drawn(2_500))
        assertNull(paced.drawn(22_000))
        paced.taken(22_500)
        assertEquals(1_500L, paced.drawn(43_000))
        paced.again()
        assertEquals(1_500L, paced.drawn(43_100))
    }
}
