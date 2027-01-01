package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListingTest {
    private val surface = ScreenNode("SurfaceView", "", "", "", listOf(0, 0, 1000, 2000), click = true)

    private fun word(said: String) = ScreenNode("Word", said, "", "", listOf(0, 0, 100, 40), click = true, pictured = true)

    private fun view(vararg nodes: ScreenNode) = ScreenView(ScreenApp("a.game", "Game"), 1000, 2000, false, nodes.toList())

    @Test fun wordsReadOffItLeaveAPictureAPicture() {
        val v = view(surface)
        assertTrue(Listing.bare(v))
        val written = v.with(listOf(word("Play Hand"), word("Discard"), word("Shop"), word("300")), listOf(7, 8, 9, 10))
        assertTrue(Listing.bare(written))
        assertEquals(listOf(0, 7, 8, 9, 10), written.ids)
        assertEquals(v, written.listed())
        assertFalse(Listing.bare(view(surface, word("x").copy(pictured = false))))
    }

    private fun post(said: String) = ScreenNode("TextView", said, "", "", listOf(0, 0, 100, 40))

    @Test fun aLikeLeavesTheFeedButAProfileDoesnt() {
        val feed = view(post("Sam"), post("Great game last night"), post("12 likes"), post("Dana"), post("New paper out"))
        val liked = view(post("Sam"), post("Great game last night"), post("13 likes"), post("Dana"), post("New paper out"))
        assertTrue(Listing.sharesMost(feed, liked))
        assertFalse(Listing.sharesMost(feed, view(post("Sam"), post("Followers"), post("Following"), post("Posts"))))
        assertFalse("another app", Listing.sharesMost(feed, feed.copy(app = ScreenApp("b.mail", "Mail"))))
        assertFalse(Listing.sharesMost(feed, null))
    }

    @Test fun onlyWordsCountAsAChange() {
        val contact = ScreenNode("Button", "Contact driver", "", "", listOf(0, 0, 100, 40), click = true)
        val a = Listing.words(view(post("Arriving in 5 min"), contact, post("•")))
        assertEquals(a, Listing.words(view(post("Arriving in 5 min"), contact, post("··"))))
        assertFalse(a == Listing.words(view(post("Arriving in 4 min"), contact, post("•"))))
        assertEquals("a picture is for the model to look at", null, Listing.words(view(surface)))
    }
}
