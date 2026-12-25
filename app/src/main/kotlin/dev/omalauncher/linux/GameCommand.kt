package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value

internal fun gameCommand(args: List<String>): PhoneAnswer {
    if (args.firstOrNull() != "balatro") return PhoneAnswer.Usage(GAME_USAGE)
    val cards = ArrayList<Balatro.Card>()
    val jokers = ArrayList<String>()
    val levels = HashMap<Balatro.Hand, Int>()
    var need: Long? = null
    var discards = 0
    var deck: List<Balatro.Card>? = null
    for (word in args.drop(1).filter { it.isNotBlank() }) {
        val key = word.substringBefore('=', "").lowercase()
        val value = word.substringAfter('=', "").trim()
        when (key) {
            "" -> cards += Balatro.card(word) ?: return PhoneAnswer.Usage("not a card: $word. $GAME_USAGE")
            "joker" -> jokers += value.lowercase().replace('_', ' ').replace('-', ' ').replace(Regex("\\s+"), " ").let { if (it.matches(Regex("[+x].*"))) it.replace(" ", "") else it }
            "level" -> {
                val hand = Balatro.hand(value.substringBefore(':')) ?: return PhoneAnswer.Usage("no such hand in $word; hands are ${Balatro.Hand.entries.joinToString(", ") { it.word.replace(' ', '_') }}")
                levels[hand] = value.substringAfter(':', "").toIntOrNull()?.takeIf { it >= 1 } ?: return PhoneAnswer.Usage("level=<hand>:<level>, such as level=flush:3")
            }
            "need" -> need = value.toLongOrNull() ?: return PhoneAnswer.Usage("need=<score>, such as need=1200")
            "discards" -> discards = value.toIntOrNull()?.takeIf { it >= 0 } ?: return PhoneAnswer.Usage("discards=<how many are left>")
            "deck" -> deck = value.split(',').map { Balatro.card(it) ?: return PhoneAnswer.Usage("not a card in deck=: $it") }
            else -> return PhoneAnswer.Usage("unknown $key=. $GAME_USAGE")
        }
    }
    if (cards.isEmpty() || cards.size > MAX_HAND) return PhoneAnswer.Usage(GAME_USAGE)
    val setup = Balatro.Setup(cards, jokers, levels, need, discards, deck)
    val plays = Balatro.plays(setup)
    val best = plays.first()
    val fields =
        mutableMapOf<String, Value>(
            "best" to play(best),
            "others" to Lst(plays.drop(1).distinctBy { it.hand to it.score }.take(OTHERS).map(::play)),
        )
    need?.let { fields["reaches"] = Bool(best.score >= it) }
    if (discards > 0 && (need == null || best.score < need)) {
        fields["discard"] =
            Lst(
                Balatro.discards(setup).take(OTHERS).map { d ->
                    Obj(
                        mapOfNotNull(
                            "cards" to Lst(d.cards.map { Str(it.toString()) }),
                            "average" to Num(d.average.toDouble()),
                            d.reaches?.let { "chance" to Num(Math.round(it * 100).toDouble()) },
                        ),
                    )
                },
            )
    }
    val known = jokers.filter { it !in KNOWN && !it.matches(Regex("[+x].*")) }
    if (!playbookGiven) {
        playbookGiven = true
        fields["playbook"] = Lst(PLAYBOOK.map(::Str))
    }
    if (known.isNotEmpty()) fields["unknown jokers"] = Lst(known.map { Str("$it: not counted; give its effect as joker=+30chips, joker=+4mult or joker=x2 in its place") })
    return PhoneAnswer.Ok(Obj(fields))
}

private fun play(p: Balatro.Play): Obj =
    Obj(
        mapOf(
            "play" to Lst(p.cards.map { Str(it.toString()) }),
            "hand" to Str(p.hand.word),
            "chips" to Num(p.chips.toDouble()),
            "mult" to Num(p.mult),
            "score" to Num(p.score.toDouble()),
        ),
    )

private fun <K, V> mapOfNotNull(vararg pairs: Pair<K, V>?): Map<K, V> = pairs.filterNotNull().toMap()

@Volatile private var playbookGiven = false

private val PLAYBOOK =
    listOf(
        "First run: set Options › Game speed to the fastest and save it with screen note, so animations don't eat time.",
        "Money: hold $25 or more from ante 2 on for the most interest; don't reroll below that unless a run-saving joker is missing.",
        "Antes 1–2: buy +mult and +chips jokers that score every hand; from ante 3, look for xMult jokers, they win runs.",
        "Pick one hand type early (pair, two pair or flush are steady), level it with its planet cards, and buy jokers that pay for it.",
        "Use discards to dig for that hand before playing; play the fewest cards that beat the blind with a margin.",
        "Skip a small blind only for a strong tag when the deck can beat the big blind anyway.",
        "Read the boss blind before the round and plan around it (one that debuffs a suit, needs 5 cards, or halves the base).",
        "Keep five jokers; sell the weakest for one that fits the build. Order matters: +mult jokers before xMult ones.",
    )

private const val MAX_HAND = 12
private const val OTHERS = 3

private val KNOWN =
    setOf(
        "joker", "greedy joker", "lusty joker", "wrathful joker", "gluttonous joker", "jolly joker", "zany joker", "mad joker", "crazy joker", "droll joker",
        "sly joker", "wily joker", "clever joker", "devious joker", "crafty joker", "half joker", "scary face", "smiley face", "even steven", "odd todd",
        "scholar", "fibonacci", "walkie talkie", "arrowhead", "onyx agate", "bloodstone", "triboulet", "photograph", "the duo", "the trio", "the family",
        "the order", "the tribe", "abstract joker", "blackboard", "banner", "mystic summit", "baron", "shoot the moon", "mime", "hack", "sock and buskin",
        "four fingers", "smeared joker", "smeared", "pareidolia", "splash", "shortcut",
    )

private const val GAME_USAGE =
    "game balatro <cards> [joker=<name>]... [level=<hand>:<n>]... [need=<score>] [discards=<n>] [deck=<cards,…>]: " +
        "cards like AS 10H KD QC.glass 7S.red stone (mods: bonus mult glass steel stone wild gold lucky foil holo poly red), " +
        "jokers by name in order (joker=greedy_joker joker=the_duo) or as an effect (joker=+30chips joker=+4mult joker=x1.5); " +
        "prints the best play with its score, the next best, and with discards left and need not reached, the best cards to discard"
