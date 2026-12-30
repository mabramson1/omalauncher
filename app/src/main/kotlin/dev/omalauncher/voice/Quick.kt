package dev.omalauncher.voice

import dev.omalauncher.skydive.Instant
import java.time.LocalTime

sealed interface Quick {
    data class Torch(
        val on: Boolean,
    ) : Quick

    data class Volume(
        val to: String,
    ) : Quick

    data class Media(
        val word: String,
        val named: Boolean,
    ) : Quick

    data class Timer(
        val seconds: Int,
    ) : Quick

    data class Alarm(
        val at: LocalTime,
    ) : Quick

    data class Quiet(
        val on: Boolean,
    ) : Quick

    data class LowEnergy(
        val on: Boolean,
    ) : Quick

    data class Open(
        val name: String,
    ) : Quick

    data class Go(
        val place: String,
    ) : Quick

    data class Scroll(
        val way: String,
        val times: Int,
    ) : Quick

    data class Agenda(
        val day: Day,
        val vague: Boolean = false,
    ) : Quick {
        enum class Day { Next, Today, Tomorrow }
    }

    data class Texts(
        val from: String?,
    ) : Quick

    enum class Fact : Quick { Time, Date, Battery, Playing, Calls }

    class Done(
        val note: String,
        val aloud: String? = null,
    )

    val asks: Boolean get() = this is Fact || this is Agenda || this is Texts

    val onScreen: Boolean get() = this is Open || this is Go || this is Scroll

    val harmless: Boolean get() = this is Torch || this is Volume || this is Media || this is Timer || this is Alarm || this is Fact && this != Fact.Calls

    val settlesMs: Long?
        get() =
            when (this) {
                is Torch, is Volume, is Quiet, is LowEnergy, is Fact -> 450
                is Media -> if (named) 450 else 700
                is Timer, is Alarm -> 900
                is Go, is Scroll -> 600
                is Agenda -> 700
                is Open, is Texts -> null
            }

    companion object {
        fun read(
            said: String,
            now: LocalTime,
        ): Quick? {
            val t = plain(said)
            if (t.isEmpty() || t.length > MOST) return null
            return torch(t) ?: volume(t) ?: media(t) ?: timer(t) ?: alarm(t, now) ?: quiet(t) ?: lowEnergy(t) ?: fact(t) ?: agenda(t) ?: texts(t) ?: screen(t, said)
        }

        private fun screen(
            t: String,
            said: String,
        ): Quick? {
            if (LOCK.matches(t)) return Go("lock")
            if (QUICK_SETTINGS.matches(t)) return Go("quick-settings")
            return when (val i = Instant.one(said)) {
                is Instant.Go -> Go(i.place).takeIf { i.times == 1 }
                is Instant.Scroll -> Scroll(i.way, i.times)
                is Instant.Open -> Open(i.name)
                else -> null
            }
        }

        private fun torch(t: String): Quick? =
            TORCH.matchEntire(t)?.let { m -> Torch((m.groupValues[1] + m.groupValues[2] + m.groupValues[3]) != "off") }

        private fun volume(t: String): Quick? {
            if (LOUDER.matches(t)) return Volume("up")
            if (SOFTER.matches(t)) return Volume("down")
            if (MUTE.matches(t)) return Volume("mute")
            if (UNMUTE.matches(t)) return Volume("unmute")
            if (FULL.matches(t)) return Volume("100")
            if (HALF.matches(t)) return Volume("50")
            val m = LEVEL.matchEntire(t) ?: return null
            val level = m.groupValues[1].toInt()
            return if (level in 0..100 && (level > 10 || m.groupValues[2].isNotEmpty())) Volume("$level") else null
        }

        private fun media(t: String): Quick? =
            MEDIA.firstNotNullOfOrNull { (word, r) -> r.matchEntire(t)?.let { m -> Media(word, named = NOUN.containsMatchIn(t)) } }

        private fun timer(t: String): Quick? {
            val length = TIMER_FOR.matchEntire(t)?.groupValues?.get(1) ?: LONG_TIMER.matchEntire(t)?.groupValues?.get(1) ?: return null
            return seconds(length)?.takeIf { it in 1..MOST_SECONDS }?.let(::Timer)
        }

        fun seconds(length: String): Int? {
            var rest = length.trim()
            var total = 0.0
            var any = false
            while (rest.isNotEmpty()) {
                val m = START.firstNotNullOfOrNull { it.find(rest) } ?: return null
                val (count, unit) = m.destructured
                total += UNIT.getValue(unit.first()) * ((if (count.isEmpty()) 0.0 else count.toDoubleOrNull() ?: 1.0) + if ("half" in m.value) 0.5 else 0.0)
                any = true
                rest = rest.substring(m.range.last + 1).trim().removePrefix("and ").trim()
            }
            return total.toInt().takeIf { any }
        }

        private fun alarm(
            t: String,
            now: LocalTime,
        ): Quick? {
            val m = ALARM.matchEntire(t) ?: return null
            val (h, min, word, meridiem, after) = m.destructured
            val tail = m.value.substringBefore(h.ifEmpty { word }) + after
            var hour = h.toIntOrNull() ?: 12
            val minute = min.toIntOrNull() ?: 0
            val half =
                when {
                    meridiem.isNotEmpty() -> meridiem.first()
                    word == "noon" -> 'p'
                    word == "midnight" || "morning" in tail -> 'a'
                    EVENING.containsMatchIn(tail) -> 'p'
                    else -> null
                }
            if (hour > 23 || minute > 59 || (half != null && hour > 12)) return null
            val tomorrow = "tomorrow" in tail
            if (half != null) {
                hour = hour % 12 + if (half == 'p') 12 else 0
            } else if (hour in 1..12) {
                val both = listOf(hour % 12, hour % 12 + 12).map { LocalTime.of(it, minute) }
                hour = if (tomorrow) both.first { it.hour in WAKING }.hour else (both.filter { it > now }.minOrNull() ?: both.min()).hour
            }
            val at = LocalTime.of(hour, minute)
            return if (tomorrow && at > now) null else Alarm(at)
        }

        private fun quiet(t: String): Quick? = DND.matchEntire(t)?.let { m -> Quiet((m.groupValues[1] + m.groupValues[2]) !in setOf("off", "disable", "turn off")) }

        private fun lowEnergy(t: String): Quick? = LOW_ENERGY.matchEntire(t)?.let { m -> LowEnergy(m.groupValues.drop(1).none { it in OFF_WORDS }) }

        private fun fact(t: String): Quick? = FACTS.entries.firstOrNull { it.value.matches(t) }?.key

        private fun agenda(t: String): Quick? =
            when {
                NEXT.matches(t) -> Agenda(Agenda.Day.Next, vague = t in VAGUE)
                DAY.matches(t) -> Agenda(if ("tomorrow" in t) Agenda.Day.Tomorrow else Agenda.Day.Today)
                else -> null
            }

        private fun texts(t: String): Quick? =
            TEXTS.firstNotNullOfOrNull { it.matchEntire(t) }?.let { m -> Texts(m.groupValues[1].takeIf { it.isNotEmpty() && it !in ANYONE }) }

        internal fun plain(said: String): String {
            var t = said.lowercase().replace('’', '\'').replace(MERIDIEM, "$1m").replace(Regex("(\\d) ?%"), "$1 percent").replace(MARKS, " ").replace(SPACE, " ").trim()
            while (true) {
                val next = t.replace(BEFORE, "").replace(AFTER, "").trim()
                if (next == t) break
                t = next
            }
            return numbers(t)
        }

        internal fun numbers(t: String): String {
            val out = ArrayList<String>()
            var tens = 0
            for (w in t.split(' ')) {
                val n = SMALL[w]
                if (tens > 0) {
                    if (n != null && n in 1..9) {
                        out += "${tens + n}"
                        tens = 0
                        continue
                    }
                    out += "$tens"
                    tens = 0
                }
                val ten = TENS[w]
                if (ten != null) tens = ten else out += n?.toString() ?: w
            }
            if (tens > 0) out += "$tens"
            return out.joinToString(" ")
        }

        private const val MOST = 90
        private const val MOST_SECONDS = 24 * 3_600
        private val WAKING = 5..16
        private val UNIT = mapOf('h' to 3_600, 'm' to 60, 's' to 1)
        private val ANYONE = setOf("anyone", "anybody", "someone")
        private val SMALL = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { (i, w) -> w to i }
        private val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety").withIndex().associate { (i, w) -> w to (i + 2) * 10 }

        private val MERIDIEM = Regex("\\b([ap])\\.? ?m\\b\\.?")
        private val MARKS = Regex("[^\\p{L}\\p{N}:' ]")
        private val SPACE = Regex("\\s+")
        private val BEFORE = Regex("^(hey|ok|okay|please|can you|could you|would you|will you|now|just|and|then|so|um|uh|alright|great|yes|yeah|go ahead and|i want you to)\\s+")
        private val AFTER = Regex("\\s+(please|for me|thanks|thank you|now|right now)$")

        private const val LAMP = "(?:the |my )?(?:flashlight|flash light|torch)"
        private const val LOW = "(?:the )?low energy(?: voice)?(?: mode)?"
        private val OFF_WORDS = setOf("off", "leave", "exit", "end", "stop", "disable")
        private val LOW_ENERGY = Regex("(?:turn|switch|put) (on|off) $LOW|(?:turn |switch |put )?$LOW(?: (on|off))?|(use|start|enter|enable|leave|exit|end|stop|disable|go (?:in|on)?to|switch to) $LOW")
        private val TORCH = Regex("(?:turn|switch|put) (on|off) $LAMP|(?:turn|switch|put) $LAMP (on|off)|$LAMP(?: (on|off))?")
        private const val SOUND = "(?:the |my )?(?:volume|sound|music|phone|media volume)"
        private val LOUDER = Regex("(?:make it )?(?:a (?:bit|little) )?louder|(?:turn|crank) (?:it|$SOUND) up(?: a (?:bit|little))?|turn up $SOUND(?: a (?:bit|little))?|volume up|(?:raise|increase) $SOUND")
        private val SOFTER = Regex("(?:make it )?(?:a (?:bit|little) )?(?:quieter|softer)|turn (?:it|$SOUND) down(?: a (?:bit|little))?|turn down $SOUND(?: a (?:bit|little))?|volume down|(?:lower|decrease|reduce) $SOUND")
        private val MUTE = Regex("mute(?: (?:it|$SOUND))?")
        private val UNMUTE = Regex("unmute(?: (?:it|$SOUND))?")
        private val FULL = Regex("(?:max|maximum|full) volume|(?:set |turn )?(?:the )?volume (?:to |on |at )?(?:max|maximum|full|the max)")
        private val HALF = Regex("half volume|(?:set |turn )?(?:the )?volume (?:to |at )?half")
        private val LEVEL = Regex("(?:set |turn )?(?:the )?volume (?:up |down )?(?:to |at )?(\\d{1,3})( percent)?")
        private const val TUNE = "(?:the |this |my )?(?:music|song|track|podcast|audiobook|playback|video|radio)"
        private val NOUN = Regex("\\b(music|song|track|podcast|audiobook|playback|video|radio)\\b")
        private val MEDIA =
            listOf(
                "pause" to Regex("pause(?: (?:it|$TUNE))?|stop $TUNE"),
                "play" to Regex("(?:play|resume|unpause|continue)(?: $TUNE)|resume|unpause|play"),
                "next" to Regex("next (?:song|track|one)|skip(?: (?:it|$TUNE))?|play the next (?:song|track|one)"),
                "previous" to Regex("(?:the )?(?:previous|last) (?:song|track)|go back a (?:song|track)|play the (?:previous|last) (?:song|track)"),
            )
        private val TIMER_FOR = Regex("(?:(?:set|start|create|make)(?: me)? )?(?:a |an |the )?timer (?:for |of |to )?(.+)")
        private val LONG_TIMER = Regex("(?:(?:set|start|create|make)(?: me)? )?(?:a |an )?((?:\\d|half|an? ).*|\\d.*) timer")
        private const val UNITS = "(hours?|hrs?|minutes?|mins?|seconds?|secs?)\\b"
        private val START =
            listOf(
                Regex("^()half (?:an? )?$UNITS"),
                Regex("^(\\d{1,4}) and (?:a )?half $UNITS"),
                Regex("^(\\d{1,4}|an?) $UNITS(?: and a half\\b)?"),
            )
        private val ALARM =
            Regex(
                "(?:(?:set|create|make)(?: me)? (?:an? |my |the )?alarm|(?:an? )?alarm|wake me(?: up)?)(?: (?:for|at|to))?" +
                    "(?: tomorrow(?: morning)? at)? (?:(\\d{1,2})(?:[: ](\\d{2}))?(?: ?o'?clock)?|(noon|midnight))(?: ?(am|pm))?((?: (?:tomorrow|tonight|today|in the morning|in the evening|in the afternoon|morning|evening))*)",
            )
        private val EVENING = Regex("tonight|evening|afternoon")
        private val DND = Regex("(turn on|turn off|enable|disable) (?:do not disturb|dnd)|(?:do not disturb|dnd)(?: (on|off))?")
        private val LOCK = Regex("lock (?:the |my )?(?:phone|screen)|lock it")
        private val QUICK_SETTINGS = Regex("(?:open |show |pull down )?(?:the |my )?quick settings")
        private val FACTS =
            mapOf(
                Fact.Time to Regex("what time is it|what's the time|what is the time|tell me the time|(?:the )?time"),
                Fact.Date to Regex("what(?:'s| is) (?:the date|today's date|the date today|today)|what day is (?:it|today)(?: today)?"),
                Fact.Battery to Regex("(?:(?:how's|how is|what's|what is|check) )?(?:my |the )?(?:phone's |phone )?battery(?: (?:level|percentage|life|doing|at|looking))*|how much battery(?: (?:do i have|is|have i got))?(?: left)?|what's my battery at"),
                Fact.Playing to Regex("what(?:'s| is) (?:playing|this song|this)(?: right now)?|what song is (?:this|playing)|what am i listening to"),
                Fact.Calls to Regex("(?:do i have )?any missed calls|did i miss any calls|did (?:anyone|anybody) call(?: me)?|who called(?: me)?|(?:my )?missed calls"),
            )
        private const val MEETING = "(?:meeting|appointment|event|thing)"
        private val NEXT = Regex("what(?:'s| is) next(?: today)?(?: on my (?:calendar|schedule|agenda))?|(?:what|when)(?:'s| is) my next $MEETING|(?:my )?next $MEETING|what do i have next")
        private val VAGUE = setOf("what's next", "what is next")
        private const val WHICH_DAY = "(?: (?:for |on )?(?:today|tomorrow))?"
        private val DAY = Regex("what(?:'s| is) on (?:my |the )?(?:calendar|schedule|agenda)$WHICH_DAY|what do i have(?: going on| on| scheduled| planned)?(?: (?:today|tomorrow))|what(?:'s| is) (?:my |the )?(?:schedule|agenda|calendar|day)(?: look(?:ing|s)? like)?$WHICH_DAY|(?:my )?(?:schedule|agenda|calendar) (?:for )?(?:today|tomorrow)|(?:what's|what does) (?:today|tomorrow) look like|what's (?:happening )?tomorrow")
        private val TEXTS =
            listOf(
                Regex("(?:do i have |are there |have i got )?any (?:new |unread |recent )?(?:texts?|text messages?)(?: from (.+))?"),
                Regex("(?:read|show|check|what's|what are)(?: me)? (?:my |the )?(?:last |latest |newest |new |recent |unread )?(?:texts?|text messages?)(?: from (.+))?"),
                Regex("what did (.+?) text(?: me)?"),
                Regex("did (.+?) text(?: me)?(?: back)?"),
            )
    }
}
