package dev.omalauncher.linux

import kotlin.random.Random

object Balatro {
    enum class Hand(
        val word: String,
        val chips: Int,
        val mult: Int,
        val chipsPerLevel: Int,
        val multPerLevel: Int,
    ) {
        HighCard("high card", 5, 1, 10, 1),
        Pair("pair", 10, 2, 15, 1),
        TwoPair("two pair", 20, 2, 20, 1),
        Three("three of a kind", 30, 3, 20, 2),
        Straight("straight", 30, 4, 30, 3),
        Flush("flush", 35, 4, 15, 2),
        FullHouse("full house", 40, 4, 25, 2),
        Four("four of a kind", 60, 7, 30, 3),
        StraightFlush("straight flush", 100, 8, 40, 4),
        Five("five of a kind", 120, 12, 35, 3),
        FlushHouse("flush house", 140, 14, 40, 4),
        FlushFive("flush five", 160, 16, 50, 3),
    }

    data class Card(
        val rank: Int,
        val suit: Char,
        val mods: Set<String> = emptySet(),
    ) {
        val stone get() = "stone" in mods
        val wild get() = "wild" in mods
        val face get() = rank in 11..13
        val chips get() = if (stone) 0 else if (rank == 14) 11 else if (rank >= 10) 10 else rank

        override fun toString(): String = (if (stone) "stone" else RANKS.getValue(rank) + suit) + mods.filter { it != "stone" }.sorted().joinToString("") { ".$it" }
    }

    data class Rules(
        val fourFingers: Boolean = false,
        val smeared: Boolean = false,
        val pareidolia: Boolean = false,
        val splash: Boolean = false,
        val shortcut: Boolean = false,
    )

    data class Setup(
        val hand: List<Card>,
        val jokers: List<String> = emptyList(),
        val levels: Map<Hand, Int> = emptyMap(),
        val need: Long? = null,
        val discards: Int = 0,
        val deck: List<Card>? = null,
    ) {
        val rules =
            Rules(
                fourFingers = "four fingers" in jokers,
                smeared = "smeared joker" in jokers || "smeared" in jokers,
                pareidolia = "pareidolia" in jokers,
                splash = "splash" in jokers,
                shortcut = "shortcut" in jokers,
            )
    }

    data class Play(
        val cards: List<Card>,
        val hand: Hand,
        val chips: Long,
        val mult: Double,
    ) {
        val score get() = (chips * mult).toLong()
    }

    data class Discard(
        val cards: List<Card>,
        val average: Long,
        val reaches: Double?,
    )

    private val RANKS = mapOf(2 to "2", 3 to "3", 4 to "4", 5 to "5", 6 to "6", 7 to "7", 8 to "8", 9 to "9", 10 to "10", 11 to "J", 12 to "Q", 13 to "K", 14 to "A")
    private val SUITS = setOf('S', 'H', 'D', 'C')
    val MODS = setOf("bonus", "mult", "glass", "steel", "stone", "wild", "gold", "lucky", "foil", "holo", "poly", "red")

    fun card(word: String): Card? {
        val parts = word.trim().split('.')
        val mods = parts.drop(1).map { it.lowercase() }.toSet()
        if (mods.any { it !in MODS }) return null
        val head = parts[0].uppercase()
        if (head == "STONE") return Card(0, '-', mods + "stone")
        if (head.length < 2) return null
        val suit = head.last()
        if (suit !in SUITS) return null
        val rank =
            when (val r = head.dropLast(1)) {
                "A" -> 14
                "K" -> 13
                "Q" -> 12
                "J" -> 11
                "T" -> 10
                else -> r.toIntOrNull()?.takeIf { it in 2..10 } ?: return null
            }
        return Card(rank, suit, mods)
    }

    fun hand(word: String): Hand? = Hand.entries.firstOrNull { it.word == word.lowercase().replace('_', ' ').replace('-', ' ') || it.name.equals(word, ignoreCase = true) }

    private fun suitsOf(
        c: Card,
        rules: Rules,
    ): Set<Char> =
        when {
            c.stone -> emptySet()
            c.wild -> SUITS
            rules.smeared -> if (c.suit in setOf('H', 'D')) setOf('H', 'D') else setOf('S', 'C')
            else -> setOf(c.suit)
        }

    fun classify(
        cards: List<Card>,
        rules: Rules = Rules(),
    ): kotlin.Pair<Hand, List<Card>> {
        val ranked = cards.filter { !it.stone }
        val byRank = ranked.groupBy { it.rank }.values.sortedWith(compareByDescending<List<Card>> { it.size }.thenByDescending { it.first().rank })
        val need = if (rules.fourFingers) 4 else 5
        val flush = SUITS.map { s -> ranked.filter { s in suitsOf(it, rules) } }.maxByOrNull { it.size }?.takeIf { it.size >= need }
        val straight = straightOf(ranked, need, rules.shortcut)
        val top = byRank.firstOrNull().orEmpty()
        val second = byRank.getOrNull(1).orEmpty()
        val straightFlush = if (flush != null && straight != null) flushStraight(ranked, need, rules) else null
        val (hand, scoring) =
            when {
                top.size >= 5 && flush != null && flush.size >= 5 -> Hand.FlushFive to top
                top.size >= 3 && second.size >= 2 && flush != null && flush.size >= 5 -> Hand.FlushHouse to (top + second)
                top.size >= 5 -> Hand.Five to top
                straightFlush != null -> Hand.StraightFlush to straightFlush
                top.size == 4 -> Hand.Four to top
                top.size >= 3 && second.size >= 2 -> Hand.FullHouse to (top + second)
                flush != null -> Hand.Flush to flush
                straight != null -> Hand.Straight to straight
                top.size == 3 -> Hand.Three to top
                top.size == 2 && second.size == 2 -> Hand.TwoPair to (top + second)
                top.size == 2 -> Hand.Pair to top
                else -> Hand.HighCard to listOfNotNull(ranked.maxByOrNull { it.rank })
            }
        val stones = cards.filter { it.stone }
        return hand to (if (rules.splash) cards else cards.filter { it in scoring } + stones).distinct()
    }

    private fun flushStraight(
        ranked: List<Card>,
        need: Int,
        rules: Rules,
    ): List<Card>? =
        SUITS.firstNotNullOfOrNull { s ->
            val suited = ranked.filter { s in suitsOf(it, rules) }
            if (suited.size >= need) straightOf(suited, need, rules.shortcut) else null
        }

    private fun straightOf(
        cards: List<Card>,
        need: Int,
        shortcut: Boolean,
    ): List<Card>? {
        val ranks = cards.map { it.rank }.toSet() + if (cards.any { it.rank == 14 }) setOf(1) else emptySet()
        for (high in 14 downTo need) {
            val run = ArrayList<Int>()
            var r = high
            var skipped = 0
            while (r >= 1 && run.size < need) {
                if (r in ranks) {
                    run += r
                    skipped = 0
                } else if (shortcut && skipped == 0 && run.isNotEmpty()) {
                    skipped = 1
                } else {
                    break
                }
                r--
            }
            if (run.size >= need) return run.map { rank -> cards.first { it.rank == rank || (rank == 1 && it.rank == 14) } }.distinct()
        }
        return null
    }

    fun score(
        played: List<Card>,
        held: List<Card>,
        setup: Setup,
    ): Play {
        val rules = setup.rules
        val (hand, scoring) = classify(played, rules)
        val level = (setup.levels[hand] ?: 1).coerceAtLeast(1)
        var chips = (hand.chips + hand.chipsPerLevel * (level - 1)).toLong()
        var mult = (hand.mult + hand.multPerLevel * (level - 1)).toDouble()
        val jokers = setup.jokers
        fun face(c: Card) = !c.stone && (c.face || rules.pareidolia)
        var firstFace = true
        for (c in played.filter { it in scoring }) {
            val times = 1 + (if ("red" in c.mods) 1 else 0) + (if ("hack" in jokers && c.rank in 2..5) 1 else 0) + (if ("sock and buskin" in jokers && face(c)) 1 else 0)
            repeat(times) {
                chips += c.chips + (if (c.stone) 50 else 0) + (if ("bonus" in c.mods) 30 else 0) + (if ("foil" in c.mods) 50 else 0)
                if ("mult" in c.mods) mult += 4
                if ("holo" in c.mods) mult += 10
                if ("glass" in c.mods) mult *= 2
                if ("poly" in c.mods) mult *= 1.5
                for (j in jokers) {
                    when (j) {
                        "greedy joker" -> if ('D' in suitsOf(c, rules)) mult += 3
                        "lusty joker" -> if ('H' in suitsOf(c, rules)) mult += 3
                        "wrathful joker" -> if ('S' in suitsOf(c, rules)) mult += 3
                        "gluttonous joker" -> if ('C' in suitsOf(c, rules)) mult += 3
                        "scary face" -> if (face(c)) chips += 30
                        "smiley face" -> if (face(c)) mult += 5
                        "even steven" -> if (!c.stone && c.rank <= 10 && c.rank % 2 == 0) mult += 4
                        "odd todd" -> if (!c.stone && (c.rank == 14 || (c.rank <= 9 && c.rank % 2 == 1))) chips += 31
                        "scholar" -> if (c.rank == 14) {
                            chips += 20
                            mult += 4
                        }
                        "fibonacci" -> if (c.rank in setOf(14, 2, 3, 5, 8)) mult += 8
                        "walkie talkie" -> if (c.rank == 10 || c.rank == 4) {
                            chips += 10
                            mult += 4
                        }
                        "arrowhead" -> if ('S' in suitsOf(c, rules)) chips += 50
                        "onyx agate" -> if ('C' in suitsOf(c, rules)) mult += 7
                        "bloodstone" -> if ('H' in suitsOf(c, rules)) mult *= 1.25
                        "triboulet" -> if (c.rank == 12 || c.rank == 13) mult *= 2
                        "photograph" -> if (face(c) && firstFace) mult *= 2
                    }
                }
            }
            if (face(c)) firstFace = false
        }
        for (c in held) {
            val times = 1 + (if ("red" in c.mods) 1 else 0) + (if ("mime" in jokers) 1 else 0)
            repeat(times) {
                if ("steel" in c.mods) mult *= 1.5
                if ("baron" in jokers && c.rank == 13) mult *= 1.5
                if ("shoot the moon" in jokers && c.rank == 12) mult += 13
            }
        }
        val kinds = classifyAll(played, rules)
        for (j in jokers) {
            val flat = FLAT.find(j)
            if (flat != null) {
                val n = flat.groupValues[2].toDouble()
                when {
                    flat.groupValues[1].lowercase() == "x" -> mult *= n
                    flat.groupValues[3].lowercase().startsWith("c") -> chips += n.toLong()
                    else -> mult += n
                }
                continue
            }
            when (j) {
                "joker" -> mult += 4
                "jolly joker" -> if (Hand.Pair in kinds) mult += 8
                "zany joker" -> if (Hand.Three in kinds) mult += 12
                "mad joker" -> if (Hand.TwoPair in kinds) mult += 10
                "crazy joker" -> if (Hand.Straight in kinds) mult += 12
                "droll joker" -> if (Hand.Flush in kinds) mult += 10
                "sly joker" -> if (Hand.Pair in kinds) chips += 50
                "wily joker" -> if (Hand.Three in kinds) chips += 100
                "clever joker" -> if (Hand.TwoPair in kinds) chips += 80
                "devious joker" -> if (Hand.Straight in kinds) chips += 100
                "crafty joker" -> if (Hand.Flush in kinds) chips += 80
                "half joker" -> if (played.size <= 3) mult += 20
                "the duo" -> if (Hand.Pair in kinds) mult *= 2
                "the trio" -> if (Hand.Three in kinds) mult *= 3
                "the family" -> if (Hand.Four in kinds) mult *= 4
                "the order" -> if (Hand.Straight in kinds) mult *= 3
                "the tribe" -> if (Hand.Flush in kinds) mult *= 2
                "abstract joker" -> mult += 3.0 * jokers.count { FLAT.find(it) == null }
                "blackboard" -> if (held.all { suitsOf(it, rules).any { s -> s == 'S' || s == 'C' } }) mult *= 3
                "banner" -> chips += 30L * setup.discards
                "mystic summit" -> if (setup.discards == 0) mult += 15
            }
        }
        return Play(played, hand, chips, mult)
    }

    private val FLAT = Regex("^([+x])\\s*(\\d+(?:\\.\\d+)?)\\s*(c|chips|m|mult)?$", RegexOption.IGNORE_CASE)

    private fun classifyAll(
        played: List<Card>,
        rules: Rules,
    ): Set<Hand> {
        val (best, _) = classify(played, rules)
        val ranked = played.filter { !it.stone }.groupBy { it.rank }.values.map { it.size }.sortedDescending()
        val has = HashSet<Hand>()
        has += best
        if ((ranked.firstOrNull() ?: 0) >= 2) has += Hand.Pair
        if ((ranked.firstOrNull() ?: 0) >= 3) has += Hand.Three
        if ((ranked.firstOrNull() ?: 0) >= 4) has += Hand.Four
        if (ranked.count { it >= 2 } >= 2 || (ranked.firstOrNull() ?: 0) >= 4) has += Hand.TwoPair
        if (best == Hand.StraightFlush) has += setOf(Hand.Straight, Hand.Flush)
        if (best == Hand.FlushHouse) has += setOf(Hand.Flush, Hand.FullHouse, Hand.TwoPair)
        if (best == Hand.FlushFive) has += Hand.Flush
        if (best == Hand.FullHouse) has += Hand.TwoPair
        return has
    }

    fun plays(setup: Setup): List<Play> {
        val cards = setup.hand
        val out = ArrayList<Play>()
        for (subset in subsets(cards.indices.toList(), 1, 5)) {
            val played = subset.map { cards[it] }
            val held = cards.filterIndexed { i, _ -> i !in subset }
            out += score(played, held, setup)
        }
        return out.sortedWith(compareByDescending<Play> { it.score }.thenBy { it.cards.size })
    }

    fun discards(
        setup: Setup,
        samples: Int = SAMPLES,
        seed: Int = 1,
    ): List<Discard> {
        if (setup.discards <= 0) return emptyList()
        val deck = (setup.deck ?: fullDeck()).toMutableList().apply { for (c in setup.hand) remove(c) }
        if (deck.isEmpty()) return emptyList()
        val random = Random(seed)
        val out = ArrayList<Discard>()
        val cards = setup.hand
        for (subset in candidates(setup)) {
            val kept = cards.filterIndexed { i, _ -> i !in subset }
            var total = 0L
            var reached = 0
            repeat(samples) {
                val drawn = deck.shuffled(random).take(subset.size)
                val best = bestScore(setup.copy(hand = kept + drawn))
                total += best
                if (setup.need != null && best >= setup.need) reached++
            }
            out += Discard(subset.map { cards[it] }, total / samples, setup.need?.let { reached.toDouble() / samples })
        }
        return out.sortedWith(compareByDescending<Discard> { it.reaches ?: 0.0 }.thenByDescending { it.average })
    }

    private fun candidates(setup: Setup): Set<List<Int>> {
        val cards = setup.hand
        val all = cards.indices.toList()
        val keeps = ArrayList<Set<Int>>()
        for (p in plays(setup).take(TOP_PLAYS)) keeps += p.cards.map { c -> cards.indexOf(c) }.toSet()
        for (s in SUITS) keeps += all.filter { s in suitsOf(cards[it], setup.rules) }.toSet()
        for (group in all.groupBy { cards[it].rank }.values) if (group.size >= 2) keeps += group.toSet()
        for (high in all.sortedByDescending { cards[it].rank }.windowed(3)) keeps += high.toSet()
        val out = LinkedHashSet<List<Int>>()
        for (keep in keeps) {
            val toss = all.filter { it !in keep }.sortedBy { cards[it].chips }.take(5)
            if (toss.isNotEmpty()) out += toss.sorted()
        }
        for (i in all) out += listOf(i)
        return out
    }

    private fun bestScore(setup: Setup): Long {
        val cards = setup.hand
        var best = 0L
        for (subset in subsets(cards.indices.toList(), 1, 5)) {
            val played = subset.map { cards[it] }
            val held = cards.filterIndexed { i, _ -> i !in subset }
            best = maxOf(best, score(played, held, setup).score)
        }
        return best
    }

    fun fullDeck(): List<Card> = SUITS.flatMap { s -> (2..14).map { Card(it, s) } }

    private fun subsets(
        items: List<Int>,
        min: Int,
        max: Int,
    ): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        fun go(
            start: Int,
            picked: List<Int>,
        ) {
            if (picked.size in min..max) out += picked
            if (picked.size == max) return
            for (i in start until items.size) go(i + 1, picked + items[i])
        }
        go(0, emptyList())
        return out
    }

    const val SAMPLES = 30
    private const val TOP_PLAYS = 8
}
