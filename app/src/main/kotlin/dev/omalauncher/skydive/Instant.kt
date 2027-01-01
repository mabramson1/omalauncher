package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.voice.Quick

internal sealed interface Instant {
    data object Stop : Instant

    data class Go(
        val place: String,
        val times: Int = 1,
    ) : Instant

    data class Scroll(
        val way: String,
        val times: Int = 1,
    ) : Instant

    data class ToTheEnd(
        val way: String,
    ) : Instant

    data class Keep(
        val way: String,
        val everyMs: Long = STEADY_MS,
        val resumes: Boolean = false,
    ) : Instant {
        val what get() = Ongoing(listOf(listOf("scroll", way)), everyMs)
    }

    data class Pace(
        val faster: Boolean,
    ) : Instant

    data class Open(
        val name: String,
    ) : Instant

    data class Tap(
        val label: String,
    ) : Instant

    data class Nth(
        val at: Int,
    ) : Instant

    data class Number(
        val id: Int,
    ) : Instant

    data class Type(
        val text: String,
    ) : Instant

    data class Search(
        val text: String,
    ) : Instant

    data object Enter : Instant

    data object Undo : Instant

    data class Numbers(
        val on: Boolean,
    ) : Instant

    data class Again(
        val times: Int,
    ) : Instant

    data class Watch(
        val name: String,
    ) : Instant

    data class Several(
        val all: List<Instant>,
    ) : Instant

    val certain: Boolean get() = this == Stop || this == Go("back") || this == Go("home") || (this is Scroll && times == 1)

    companion object {
        const val STEADY_MS = 2_000L

        fun read(said: String): Instant? = several(said) ?: one(said)

        private fun several(said: String): Instant? {
            val parts = ArrayList<Pair<String, Instant>>()
            var from = 0
            var gap = ""
            val text = said.trim().trimEnd('.', '!', '?')
            for (m in BETWEEN.findAll(text) + null) {
                val part = text.substring(from, m?.range?.first ?: text.length)
                if (part.isNotBlank() && plain(part).isNotEmpty()) {
                    val read = one(part)?.takeIf { it !is Number && it !is Numbers && it !is Keep && it !is Pace && it !is Again && it !is Watch && it != Stop && it != Undo }
                    if (read != null) {
                        parts += part to read
                    } else {
                        val last = parts.removeLastOrNull() ?: return null
                        val whole = last.first + gap + part
                        parts += whole to (one(whole) ?: return null)
                    }
                }
                gap = m?.value.orEmpty()
                from = (m?.range?.last ?: 0) + 1
            }
            return if (parts.size in 2..MOST_STEPS) Several(parts.map { it.second }) else null
        }

        fun one(said: String): Instant? {
            val text = plain(said)
            return when {
                text.isEmpty() -> null
                STOP.matches(text) -> Stop
                ENTER.matches(text) -> Enter
                UNDO.matches(text) -> Undo
                HOME.matches(text) -> Go("home")
                RECENTS.matches(text) -> Go("recents")
                NOTIFICATIONS.matches(text) -> Go("notifications")
                SHOW_NUMBERS.matches(text) -> Numbers(true)
                HIDE_NUMBERS.matches(text) -> Numbers(false)
                FASTER.matches(text) -> Pace(faster = true)
                SLOWER.matches(text) -> Pace(faster = false)
                HANDS_FREE.matches(asked(said)) -> Keep("down", Ongoing.USUAL_MS)
                else -> watch(text) ?: back(text) ?: again(words(said)) ?: scroll(text) ?: number(text) ?: typed(said) ?: search(said) ?: nth(text) ?: OPEN.matchEntire(text)?.let { Open(it.groupValues[1]) } ?: TAP.matchEntire(text)?.let { Tap(it.groupValues[1]) }
            }
        }

        private fun watch(text: String): Instant? = WATCH.matchEntire(text)?.let { m -> Watch(m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()) }

        private fun back(text: String): Instant? = BACK.matchEntire(text)?.let { m -> Go("back", times(m.groupValues[1])) }

        private fun again(text: String): Instant? = AGAIN.matchEntire(text)?.let { m -> Again(times(m.groupValues[1])) }

        private fun scroll(text: String): Instant? {
            KEEP.matchEntire(text)?.let { m -> return Keep(m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { "down" }, resumes = m.value in GOES_ON) }
            END.matchEntire(text)?.let { m -> return ToTheEnd(if (m.groupValues.drop(1).any { it == "up" || it == "top" }) "up" else "down") }
            val m = SCROLL.matchEntire(text) ?: return null
            return Scroll(if (m.groupValues[1] == "swipe") OPPOSITE.getValue(m.groupValues[2]) else m.groupValues[2], times(m.groupValues[3]))
        }

        private fun number(text: String): Instant? = NUMBER.matchEntire(Quick.numbers(text))?.let { Number(it.groupValues[1].toInt()) }

        private fun nth(text: String): Instant? = NTH.matchEntire(text)?.let { m -> ORDINALS[m.groupValues[1]]?.let(::Nth) }

        private fun typed(said: String): Instant? =
            TYPE.matchEntire(opened(said))?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && !COMPOSES.containsMatchIn(it) }?.let(::Type)

        private fun search(said: String): Instant? =
            SEARCH.matchEntire(opened(said))?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && !ELSEWHERE.containsMatchIn(it) }?.let(::Search)

        private fun opened(said: String): String {
            var t = said.trim().trimEnd('.', '!', '?', ',').trim()
            while (true) {
                val next = t.replace(POLITE, "")
                if (next == t) return t
                t = next
            }
        }

        private fun times(words: String): Int {
            val t = Quick.numbers(words.trim())
            return if (t.isEmpty() || t == "once") 1 else if (t == "twice") 2 else t.substringBefore(' ').toIntOrNull()?.coerceIn(1, MOST_TIMES) ?: 1
        }

        fun app(
            name: String,
            labels: List<String>,
        ): String? {
            val exact = labels.filter { plain(it) == plain(name) }
            if (exact.isNotEmpty()) return exact.distinct().singleOrNull()
            val want = bare(name)
            return labels.filter { bare(it) == want }.distinct().singleOrNull()
        }

        private fun bare(name: String) = plain(name).replace(MAKER, "").replace(" ", "")

        fun target(
            label: String,
            view: ScreenView,
        ): Int? {
            val want = plain(label)
            if (want.isEmpty()) return null
            val able = view.nodes.withIndex().filter { (_, n) -> n.click && !n.disabled }
            val exact = able.filter { (_, n) -> n.said.any { plain(it) == want } }
            if (exact.isNotEmpty()) return alone(exact)?.let { view.ids[it.index] }
            if (want.length < LOOSE_LETTERS) return null
            val starts = able.filter { (_, n) -> n.said.any { plain(it).startsWith("$want ") } }
            val loose = starts.ifEmpty { able.filter { (_, n) -> n.said.any { " ${plain(it)} ".contains(" $want ") } } }
            return alone(loose)?.takeIf { it.value.said.all { s -> s.length <= LOOSE_LABEL } }?.let { view.ids[it.index] }
        }

        private fun alone(hits: List<IndexedValue<ScreenNode>>): IndexedValue<ScreenNode>? {
            val small = hits.minByOrNull { area(it.value.bounds) } ?: return null
            return small.takeIf { hits.all { h -> h.value.bounds != small.value.bounds && inside(small.value.bounds, h.value.bounds) || h === small } }
        }

        fun pick(
            at: Int,
            view: ScreenView,
        ): Int? {
            val rows =
                view.nodes.withIndex().filter { (_, n) ->
                    n.click && !n.disabled && !n.edit && n.said.isNotEmpty() && generateSequence(n.parent) { view.nodes[it].parent }.any { view.nodes[it].scroll }
                }
            val outer = rows.filter { r -> rows.none { o -> o !== r && o.value.bounds != r.value.bounds && inside(r.value.bounds, o.value.bounds) } }
            val widest = outer.maxOfOrNull { width(it.value.bounds) } ?: return null
            val list = outer.filter { width(it.value.bounds) >= widest * ROW_PART }.sortedWith(compareBy({ it.value.bounds[1] }, { it.value.bounds[0] }))
            if (list.size < LEAST_ROWS) return null
            return (if (at < 0) list.getOrNull(list.size + at) else list.getOrNull(at - 1))?.let { view.ids[it.index] }
        }

        private fun width(b: List<Int>) = b[2] - b[0]

        private fun area(b: List<Int>) = (b[2] - b[0]).toLong() * (b[3] - b[1])

        private fun inside(
            a: List<Int>,
            b: List<Int>,
        ) = a[0] >= b[0] && a[1] >= b[1] && a[2] <= b[2] && a[3] <= b[3]

        fun same(
            a: String,
            b: String,
        ): Boolean = plain(a) == plain(b)

        private fun asked(said: String): String {
            var t = words(said)
            while (true) t = t.replace(BEFORE, "").also { if (it == t) return t }
        }

        private fun words(text: String) = text.lowercase().replace(PUNCTUATION, " ").replace(SPACE, " ").trim()

        fun plain(text: String): String {
            var t = words(text)
            while (true) {
                val next = t.replace(BEFORE, "").replace(AFTER, "").trim()
                if (next == t) return t
                t = next
            }
        }

        private const val MOST_STEPS = 6
        private const val MOST_TIMES = 10
        private const val LOOSE_LETTERS = 3
        private const val LOOSE_LABEL = 60
        private const val ROW_PART = 0.6
        private const val LEAST_ROWS = 2
        private const val TIMES = "( (?:once|twice|(?:\\d+|two|three|four|five|six|seven|eight|nine|ten) times))?"
        private val BETWEEN = Regex("\\s*[,;.]\\s+(?:and then |and |then )?|\\s+(?:and then|then|and)\\s+", RegexOption.IGNORE_CASE)
        private val PUNCTUATION = Regex("[^\\p{L}\\p{N}+&' ]")
        private val SPACE = Regex("\\s+")
        private val BEFORE = Regex("^(hey|ok|okay|please|can you|could you|would you|now|just|and|then|so|um|uh|alright|great|good|yes|yeah)\\s+")
        private val AFTER = Regex("\\s+(please|now|for me|thanks|thank you|again)$")
        private val POLITE = Regex("^(?:hey|ok|okay|please|can you|could you|would you|now|just|and|then|so|um|uh)[,\\s]+", RegexOption.IGNORE_CASE)
        private val MAKER = Regex("^(google|samsung|microsoft|the) | (app|mobile)$")
        private val WATCH = Regex("(?:watch me|let me show you|i'll show you)|(?:watch(?: me| how i)|(?:let me|i'll) show you how (?:i|to)|learn how (?:i|to)) (.+)")
        private val STOP = Regex("(stop|stop it|stop that|stop now|stop scrolling|wait|wait wait|hold on|cancel|cancel that|never mind|nevermind|halt|freeze|(stop|turn off) (the )?autopilot|autopilot off)")
        private val UNDO = Regex("undo|undo (?:that|it|this|the last (?:one|thing|step))|(?:take|put|change|turn|switch) (?:that|it|this) back(?: (?:how|the way) it was)?|reverse (?:that|it)")
        private val BACK = Regex("(?:go )?back(?: a (?:screen|page))?$TIMES")
        private val HOME = Regex("(go )?home|(go to )?(the |my )?home screen")
        private val RECENTS = Regex("((show|open) )?(the |my )?(recents|recent apps|app switcher)")
        private val NOTIFICATIONS = Regex("((show|open|pull down|check) )(the |my )?(notifications|notification shade)")
        private val ENTER = Regex("(?:press|hit|tap) (?:enter|return)(?: key)?(?: on the keyboard)?|enter")
        private val SCROLL = Regex("(scroll|page|swipe) (up|down|left|right)(?: a (?:bit|little|page)| more| further)?$TIMES")
        private val KEEP = Regex("keep (?:on )?(?:scrolling|going)(?: (up|down))?|scroll (up|down) (?:slowly|continuously|until i say stop)")
        private val GOES_ON = setOf("keep going", "keep on going")
        private const val FEED = "(?: (?:this|it|that|(?:my|the|this) (?:feed|timeline|page|posts|tweets|videos|reels|shorts|list)))"
        private const val ALONG = "(?: for me| for a while| by yourself| by itself| on your own| on its own| automatically| please| now)*"
        private val HANDS_FREE = Regex("(?:doom ?scroll(?:ing)?|auto ?scroll(?:ing)?)(?: through)?$FEED?$ALONG|(?:start )?scroll(?:ing)?(?: down)? through$FEED$ALONG|(?:start )?scroll(?:ing)? (?:for me|for a while|by yourself|by itself|on your own|on its own|automatically)$ALONG")
        private val FASTER = Regex("(?:(?:a|bit|little|much|go|scroll|even) )*(?:faster|quicker)|speed (?:it )?up|(?:that's |it's )?too slow")
        private val SLOWER = Regex("(?:(?:a|bit|little|much|go|scroll|even) )*slower|slow (?:it )?down|not so fast|(?:that's |it's )?too fast")
        private val END = Regex("(?:scroll|go|jump|take me)(?: all the way)?(?: back)?(?: (up|down))? to the (?:very )?(top|bottom|end)(?: of (?:the|this) (?:page|list|screen))?|scroll all the way (up|down)")
        private val AGAIN = Regex("(?:do (?:that|it|this) )?(?:again|one more time|once more)|repeat(?: that)?|((?:\\d+|two|three|four|five|six|seven|eight|nine|ten) more times)")
        private val NUMBER = Regex("(?:(?:tap|click|press|hit|select|choose|open|pick)(?: on)? )?(?:number )?(\\d{1,3})")
        private val SHOW_NUMBERS = Regex("(?:(?:show|turn on|display|give)(?: me)? )?(?:the )?(?:numbers|labels)(?: on)?")
        private val HIDE_NUMBERS = Regex("(?:hide|turn off|remove|clear)(?: the)? (?:numbers|labels)|(?:numbers|labels) off")
        private val TYPE = Regex("type(?: in| out)? (.+)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val COMPOSES = Regex("^(?:an? (?:message|email|e-mail|reply|text|note|response|comment)|something|it|that|this|what|whatever)\\b", RegexOption.IGNORE_CASE)
        private val SEARCH = Regex("(?:search(?: for| up)?|look up) (.+)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val ELSEWHERE = Regex("\\bon (?:the |my )?\\S+$|^(?:my|this|the (?:web|internet|page|app)|here)\\b| for ", RegexOption.IGNORE_CASE)
        private const val THING = "(?: (?:one|item|result|video|option|link|row|email|message|song|post|photo|picture|thing|entry|story|product))?"
        private val NTH = Regex("(?:tap|click|press|open|select|choose|pick|play)(?: on)? (?:the )?(first|top|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|last|bottom|1st|2nd|3rd|4th|5th|6th|7th|8th|9th|10th)$THING")
        private val ORDINALS =
            listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth").withIndex().associate { (i, w) -> w to i + 1 } +
                listOf("1st", "2nd", "3rd", "4th", "5th", "6th", "7th", "8th", "9th", "10th").withIndex().associate { (i, w) -> w to i + 1 } +
                mapOf("top" to 1, "last" to -1, "bottom" to -1)
        private val OPEN = Regex("(?:open|launch|start|go to|switch to|bring up)(?: up)?(?: the| my)? (.+?)(?: app)?")
        private val TAP = Regex("(?:tap|click|press|hit|select|choose)(?: on)?(?: the)? (.+?)(?: button| icon| tab| link)?")
        private val OPPOSITE = mapOf("up" to "down", "down" to "up", "left" to "right", "right" to "left")
    }
}
