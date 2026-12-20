package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BalatroTest {
    private fun cards(vararg words: String) = words.map { Balatro.card(it)!! }

    private fun score(
        vararg words: String,
        jokers: List<String> = emptyList(),
        levels: Map<Balatro.Hand, Int> = emptyMap(),
    ) = Balatro.score(cards(*words), emptyList(), Balatro.Setup(cards(*words), jokers, levels))

    @Test fun cardsReadLikeTheGameShowsThem() {
        assertEquals(Balatro.Card(14, 'S'), Balatro.card("AS"))
        assertEquals(Balatro.Card(10, 'H'), Balatro.card("10h"))
        assertEquals(Balatro.Card(13, 'D', setOf("glass", "red")), Balatro.card("KD.glass.red"))
        assertTrue(Balatro.card("stone")!!.stone)
        assertNull(Balatro.card("1S"))
        assertNull(Balatro.card("AX"))
        assertNull(Balatro.card("AS.shiny"))
    }

    @Test fun handsScoreAsInTheGame() {
        assertEquals(Balatro.Hand.Flush, score("AS", "KS", "QS", "JS", "9S").hand)
        assertEquals(340L, score("AS", "KS", "QS", "JS", "9S").score)
        assertEquals(1208L, score("AS", "KS", "QS", "JS", "10S").score)
        assertEquals(Balatro.Hand.Straight, score("5H", "4D", "3C", "2S", "AH").hand)
        assertEquals(60L, score("KH", "KD").score)
        assertEquals(30L * 2, score("KH", "KD", "3C").score)
        assertEquals(Balatro.Hand.FullHouse, score("9H", "9D", "9C", "4S", "4H").hand)
        assertEquals(16L, score("AS").score)
    }

    @Test fun levelsModsAndJokersCount() {
        assertEquals((65L + 50) * 8, score("AS", "KS", "QS", "JS", "9S", levels = mapOf(Balatro.Hand.Flush to 3)).score)
        assertEquals(30L * 6, score("KH", "KD", jokers = listOf("joker")).score)
        assertEquals(120L, score("KH.glass", "KD").score)
        assertEquals(30L * 2 * 2, score("KH", "KD", jokers = listOf("the duo")).score)
        assertEquals(30L * (2 + 4) * 2, score("KH", "KD", jokers = listOf("+4mult", "x2")).score)
        assertEquals((30L + 30) * 2, score("KH", "KD", jokers = listOf("+30chips")).score)
        assertEquals(Balatro.Hand.Flush, Balatro.score(cards("AS", "KS", "QS", "9S"), emptyList(), Balatro.Setup(cards("AS"), listOf("four fingers"))).hand)
    }

    @Test fun theBestPlayIsFound() {
        val best = Balatro.plays(Balatro.Setup(cards("2C", "AS", "KS", "3D", "QS", "JS", "10S", "9H"))).first()
        assertEquals(Balatro.Hand.StraightFlush, best.hand)
        assertEquals(1208L, best.score)
    }

    @Test fun discardsAreRankedByTheChanceOfReachingTheBlind() {
        val setup = Balatro.Setup(cards("AS", "KS", "QS", "7S", "2H", "3C", "8D", "4H"), need = 300, discards = 2)
        val discards = Balatro.discards(setup)
        assertTrue(discards.isNotEmpty())
        assertTrue(discards.all { it.reaches!! in 0.0..1.0 })
        assertTrue(discards.zipWithNext().all { (a, b) -> a.reaches!! >= b.reaches!! })
    }

    @Test fun theCommandPrintsTheBestPlay() {
        val text = gameCommand(listOf("balatro", "AS", "KS", "QS", "JS", "10S", "9H", "2C", "3D")).text
        assertTrue(text, text.startsWith("ok\n") && text.contains("\"hand\":\"straight flush\"") && text.contains("\"score\":1208"))
        assertTrue(gameCommand(listOf("balatro", "ZZ")).text.startsWith("usage: not a card"))
        assertTrue(gameCommand(listOf("chess", "e4")).text.startsWith("usage: game balatro"))
        assertTrue(gameCommand(listOf("balatro", "AS", "joker=mystery_card")).text.contains("unknown jokers"))
        assertTrue(gameCommand(listOf("balatro", "AS", "level=flush:3", "need=99999", "discards=1")).text.contains("\"discard\""))
    }
}
