package dev.omalauncher.system

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class HomeRule(
    val page: Int?,
    val days: Set<DayOfWeek>? = null,
    val from: LocalTime? = null,
    val to: LocalTime? = null,
    val near: Place? = null,
    val dnd: Boolean = false,
    val hide: Set<String> = emptySet(),
    val during: String? = null,
    val charging: Boolean = false,
    val bluetooth: String? = null,
    val notified: String? = null,
    val then: String? = null,
) {
    data class Place(
        val lat: Double,
        val lon: Double,
        val metres: Double,
    )

    val needsLocation get() = near != null

    fun matches(
        now: LocalDateTime,
        location: Pair<Double, Double>?,
    ): Boolean = matches(Situation(now, location))

    fun matches(situation: Situation): Boolean = notified == null && holds(situation)

    fun hears(
        notification: Heard,
        situation: Situation,
    ): Boolean = notified != null && listOf(notification.app, notification.pkg, notification.title, notification.text).any { it.contains(notified, ignoreCase = true) } && holds(situation)

    private fun holds(situation: Situation): Boolean {
        val now = situation.now
        val location = situation.location
        if (charging && !situation.charging) return false
        if (bluetooth != null && situation.bluetooth.none { it.contains(bluetooth, ignoreCase = true) }) return false
        if (during != null) {
            val t = now.atZone(ZoneId.systemDefault()).toEpochSecond()
            if (situation.events.none { t >= it.start && t < it.end && (it.title.contains(during, ignoreCase = true) || it.calendar.contains(during, ignoreCase = true)) }) return false
        }
        if (days != null && now.dayOfWeek !in days) return false
        if (from != null && to != null) {
            val t = now.toLocalTime()
            val inside = if (from <= to) t >= from && t < to else t >= from || t < to
            if (!inside) return false
        }
        if (near != null) {
            val (lat, lon) = location ?: return false
            if (HomeSchedule.metresBetween(lat, lon, near.lat, near.lon) > near.metres) return false
        }
        return true
    }
}

data class Situation(
    val now: LocalDateTime,
    val location: Pair<Double, Double>?,
    val events: List<Happening> = emptyList(),
    val charging: Boolean = false,
    val bluetooth: List<String> = emptyList(),
)

data class Happening(
    val title: String,
    val calendar: String,
    val start: Long,
    val end: Long,
)

data class Heard(
    val app: String,
    val pkg: String,
    val title: String,
    val text: String,
)

object HomeSchedule {
    private val DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    private val TIME = Regex("""^(\d{1,2}):(\d{2})-(\d{1,2}):(\d{2})$""")
    private val METRES = Regex("""^(\d+(?:\.\d+)?)(m|km)$""")

    data class Parsed(
        val rules: List<HomeRule>,
        val problems: List<String>,
    )

    fun parse(lines: List<String>): Parsed {
        val rules = ArrayList<HomeRule>()
        val problems = ArrayList<String>()
        for (line in lines) parseRule(line)?.let { it.fold({ r -> rules += r }, { e -> problems += "home.schedule \"$line\": ${e.message}" }) }
        return Parsed(rules, problems)
    }

    fun problem(line: String): String? = parseRule(line)?.exceptionOrNull()?.message

    fun page(
        rules: List<HomeRule>,
        now: LocalDateTime,
        location: Pair<Double, Double>?,
    ): Int? = page(rules, Situation(now, location))

    fun page(
        rules: List<HomeRule>,
        situation: Situation,
    ): Int? = rules.firstOrNull { it.page != null && it.matches(situation) }?.page

    private val WORD = Regex(""""[^"]*"|\S+""")
    private val ACTIONS = listOf("app:", "run:", "ask:", "agent:", "task:", "sh:", "notify:")
    private val PLAIN_ACTIONS = setOf("drawer", "voice", "settings", "lock")

    fun actionProblem(action: String): String? {
        val a = action.trim()
        val prefix = ACTIONS.firstOrNull { a.startsWith(it) }
        return when {
            prefix != null -> if (a.removePrefix(prefix).isBlank()) "$prefix needs something after it" else null
            a in PLAIN_ACTIONS || a.endsWith(".owl") -> null
            else -> "do takes app:<package>, run:<command>, sh:<command>, ask:<prompt>, agent:<prompt>, task:<saved screen task>, notify:<text>, drawer, voice, settings, lock or a panel's .owl file"
        }
    }

    private fun parseRule(line: String): Result<HomeRule>? {
        val found = WORD.findAll(line).toList()
        if (found.isEmpty()) return null
        val doAt = found.indexOfFirst { it.value.equals("do", ignoreCase = true) }
        val then = if (doAt < 0) null else line.substring(found[doAt].range.last + 1).trim()
        val head = (if (doAt < 0) found else found.take(doAt)).map { it.value.removeSurrounding("\"") }.filter { it.isNotEmpty() }
        return runCatching {
            var during: String? = null
            var charging = false
            var bluetooth: String? = null
            var notified: String? = null
            var page: Int? = null
            var dnd = false
            var hide = emptySet<String>()
            var days: Set<DayOfWeek>? = null
            var from: LocalTime? = null
            var to: LocalTime? = null
            var near: HomeRule.Place? = null
            var i = 0
            while (i < head.size) {
                val w = head[i].lowercase()
                when {
                    w == "page" -> {
                        page = head.getOrNull(i + 1)?.toIntOrNull() ?: throw IllegalArgumentException("page takes a whole number")
                        i += 2
                    }
                    w == "dnd" -> {
                        dnd = true
                        i++
                    }
                    w == "charging" -> {
                        charging = true
                        i++
                    }
                    w == "during" || w == "bluetooth" || w == "notified" -> {
                        val what = head.getOrNull(i + 1)?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("$w takes a word, or words in quotes, to look for")
                        when (w) {
                            "during" -> during = what
                            "bluetooth" -> bluetooth = what
                            else -> notified = what
                        }
                        i += 2
                    }
                    w == "hide" -> {
                        hide = head.getOrNull(i + 1)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()?.takeIf { it.isNotEmpty() }
                            ?: throw IllegalArgumentException("hide takes apps' package names, comma-separated")
                        i += 2
                    }
                    w == "near" -> {
                        val (lat, lon) = head.getOrNull(i + 1)?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 } ?: throw IllegalArgumentException("near takes <lat>,<lon> and a distance, like near 40.79,-73.95 400m")
                        val m = head.getOrNull(i + 2)?.lowercase()?.let(METRES::matchEntire) ?: throw IllegalArgumentException("near takes a distance after the place, like 400m or 2km")
                        val metres = m.groupValues[1].toDouble() * if (m.groupValues[2] == "km") 1000 else 1
                        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "near: $lat,$lon isn't a place on Earth" }
                        near = HomeRule.Place(lat, lon, metres)
                        i += 3
                    }
                    TIME.matches(w) -> {
                        val g = TIME.matchEntire(w)?.groupValues ?: throw IllegalArgumentException("$w isn't a time range")
                        from = time(g[1], g[2])
                        to = time(g[3], g[4])
                        i++
                    }
                    else -> {
                        days = days(w)
                        i++
                    }
                }
            }
            if (then != null) actionProblem(then)?.let { throw IllegalArgumentException(it) }
            if (notified != null) {
                require(then != null) { "notified takes do <action>, to run for each notification it hears" }
                require(page == null && !dnd && hide.isEmpty()) { "notified is a moment, not a while: it takes do <action>, not page, dnd or hide" }
            }
            require(page != null || dnd || hide.isNotEmpty() || then != null) { "says what to do: page <n>, dnd, hide <packages> or do <action>" }
            HomeRule(page, days, from, to, near, dnd, hide, during, charging, bluetooth, notified, then)
        }
    }

    private fun time(
        h: String,
        m: String,
    ): LocalTime {
        val hour = h.toInt()
        val minute = m.toInt()
        require(hour in 0..24 && minute in 0..59 && (hour < 24 || minute == 0)) { "$h:$m isn't a time" }
        return if (hour == 24) LocalTime.MAX else LocalTime.of(hour, minute)
    }

    private fun days(word: String): Set<DayOfWeek> {
        if (word == "daily") return DayOfWeek.entries.toSet()
        if (word == "weekdays") return DayOfWeek.entries.take(5).toSet()
        if (word == "weekends") return DayOfWeek.entries.drop(5).toSet()
        val out = LinkedHashSet<DayOfWeek>()
        for (part in word.split(',')) {
            val range = part.split('-')
            val ends = range.map { d -> DAYS.indexOf(d.take(3)).takeIf { it >= 0 && d.length >= 3 } ?: throw IllegalArgumentException("\"$part\" isn't a day; mon to sun, daily, weekdays or weekends, or a time like 08:00-17:30") }
            when (ends.size) {
                1 -> out += DayOfWeek.of(ends[0] + 1)
                2 -> {
                    var d = ends[0]
                    while (true) {
                        out += DayOfWeek.of(d + 1)
                        if (d == ends[1]) break
                        d = (d + 1) % 7
                    }
                }
                else -> throw IllegalArgumentException("\"$part\" isn't a day range")
            }
        }
        return out
    }

    fun metresBetween(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
