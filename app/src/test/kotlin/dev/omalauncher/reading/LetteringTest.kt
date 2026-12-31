package dev.omalauncher.reading

import dev.omalauncher.linux.Pixels
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LetteringTest {
    private val letters = listOf("a", "b", "c", "d")

    private fun map(
        width: Int,
        height: Int,
        vararg areas: IntArray,
    ) = FloatArray(width * height) { i -> if (areas.any { (l, t, r, b) -> i % width in l until r && i / width in t until b }) 0.9f else 0.05f }

    private fun said(
        vararg at: Int,
        classes: Int = letters.size + 2,
    ) = FloatArray(at.size * classes) { i -> if (at[i / classes] == i % classes) 0.95f else 0.01f }

    @Test fun aPictureGoesInAMultipleOf32() {
        assertEquals(576 to 1280, Lettering.finds(1080, 2340))
        assertEquals(1280 to 576, Lettering.finds(2340, 1080))
        assertEquals(320 to 192, Lettering.finds(320, 200))
    }

    @Test fun writtenSpotsAreFoundWithRoomAroundThem() {
        val spots = Lettering.spots(map(100, 100, intArrayOf(10, 20, 60, 30), intArrayOf(10, 60, 40, 72)), 100, 100, 200, 400)
        assertEquals(2, spots.size)
        val first = spots.minBy { it.top }
        assertEquals(true, first.left in 0..19 && first.right in 121..140 && first.top in 50..79 && first.bottom in 121..150)
    }

    @Test fun specksAreNotWriting() {
        assertEquals(0, Lettering.spots(map(100, 100, intArrayOf(10, 20, 12, 22)), 100, 100, 100, 100).size)
    }

    @Test fun repeatedLettersNeedAGapBetweenThem() {
        assertEquals("abba", Lettering.text(said(1, 1, 0, 2, 0, 2, 2, 1), 8, letters))
        assertEquals("a b", Lettering.text(said(1, 5, 2), 3, letters))
    }

    @Test fun whatIsHardlyReadIsLeftOut() {
        assertEquals("", Lettering.text(FloatArray(4 * 6) { if (it % 6 == it / 6) 0.3f else 0.1f }, 4, letters))
        assertEquals("", Lettering.text(said(0, 0, 0), 3, letters))
    }

    @Test fun wordsNextToEachOtherAreOneLabel() {
        val words =
            listOf(
                Word("Hand", 220, 102, 300, 138),
                Word("Play", 120, 100, 205, 140),
                Word("Discard", 600, 100, 760, 140),
                Word("Score", 120, 160, 220, 200),
            )
        assertEquals(listOf("Play Hand", "Discard", "Score"), Lettering.joined(words).map { it.text })
        assertEquals(listOf(120, 100, 300, 140), Lettering.joined(words)[0].let { listOf(it.left, it.top, it.right, it.bottom) })
    }

    @Test fun aSmallLabelIsNotPartOfABigOneBesideIt() {
        assertEquals(2, Lettering.joined(listOf(Word("300", 100, 100, 200, 180), Word("points", 215, 140, 300, 165))).size)
    }

    @Test fun aPieceIsScaledSmoothly() {
        val p = Pixels(2, 1, intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()))
        val out = Lettering.scaled(p, 0, 0, 2, 1, 4, 1)
        assertArrayEquals(intArrayOf(0, 64, 191, 255), IntArray(4) { out[it] and 0xFF })
    }
}
