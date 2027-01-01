package dev.omalauncher.skydive

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal class LookUp(
    private val sources: List<Source>,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val scrub: (String) -> String = { it },
) {
    class Source(
        val name: String,
        val read: suspend () -> List<Found>?,
    )

    data class Found(
        val at: Long,
        val title: String,
        val more: String = "",
        val notes: String = "",
        val until: Long? = null,
        val allDay: Boolean = false,
    )

    private class Hit(
        val source: String,
        val found: Found,
        val score: Int,
    )

    suspend fun look(words: String): String {
        val time = now()
        val read = coroutineScope { sources.map { async { it.name to it.read() } }.awaitAll() }
        val wanted = wanted(words)
        val hits =
            read
                .flatMap { (name, all) -> all.orEmpty().map { Hit(name, it, score(it.title + " " + it.more + " " + it.notes, wanted)) } }
                .filter { it.score > 0 }
                .sortedWith(compareBy({ -it.score }, { abs(it.found.at - time) }))
                .take(MOST)
        val next = read.firstOrNull { it.first == CALENDAR }?.second.orEmpty().filter { (it.until ?: it.at) >= time }.sortedBy { it.at }.take(MOST_NEXT)
        val closed = read.filter { it.second == null }.map { it.first }
        return buildString {
            append("Now it's ").append(DATE.format(at(time))).append('.')
            if (hits.isEmpty()) append("\nNothing there has any of these words.") else append("\nFound:")
            for (h in hits) append("\n").append(h.source).append(", ").append(whenIs(h.found)).append(": ").append(scrub(told(h.found, wanted)))
            if (next.isNotEmpty()) append("\nNext in the calendar: ").append(next.joinToString("; ") { whenIs(it) + " " + scrub(short(it.title, TITLE)) })
            if (closed.isNotEmpty()) append("\nThe phone may not read: ").append(closed.joinToString(", "))
        }
    }

    private fun told(
        f: Found,
        wanted: Set<String>,
    ): String {
        val notes = f.notes.takeIf { score(it, wanted) > 0 }?.let { "notes: " + around(it, wanted) }.orEmpty()
        return listOf(short(f.title, TITLE), around(f.more, wanted), notes).filter { it.isNotEmpty() }.joinToString("; ")
    }

    private fun around(
        text: String,
        wanted: Set<String>,
    ): String {
        val plain = text.replace(SPACE, " ").trim()
        if (plain.length <= SNIPPET) return plain
        val hit = WORD.findAll(plain).firstOrNull { m -> wanted.any { fits(m.value.lowercase(), it) } }?.range?.first ?: 0
        val from = (hit - SNIPPET / 3).coerceIn(0, plain.length - SNIPPET)
        return (if (from > 0) "…" else "") + plain.substring(from, from + SNIPPET) + if (from + SNIPPET < plain.length) "…" else ""
    }

    private fun whenIs(f: Found): String {
        val from = at(f.at)
        val to = f.until?.let { at(if (f.allDay) it - 1 else it) }
        val style = if (f.allDay) DAY else MINUTE
        return style.format(from) + if (to != null && to.toLocalDate() != from.toLocalDate()) " to " + style.format(to) else ""
    }

    private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)

    companion object {
        const val CALENDAR = "calendar"
        private const val MOST = 10
        private const val MOST_NEXT = 5
        private const val TITLE = 80
        private const val SNIPPET = 150
        private const val LEAST_LETTERS = 3
        private const val JOINED_LETTERS = 6
        private const val ENDING = 2
        private val DATE = DateTimeFormatter.ofPattern("EEE MMM d yyyy HH:mm", Locale.ENGLISH)
        private val DAY = DateTimeFormatter.ofPattern("EEE MMM d", Locale.ENGLISH)
        private val MINUTE = DateTimeFormatter.ofPattern("EEE MMM d HH:mm", Locale.ENGLISH)
        private val WORD = Regex("[\\p{L}\\p{N}]+")
        private val SPACE = Regex("\\s+")
        private val SMALL =
            ("the and for with from that this what when where which who how are was were has have had does did will would can could should you your our his her its their them they she him " +
                "about into out any all not but there here get got just now then than tell time date day").split(' ').toSet()

        private fun short(
            text: String,
            most: Int,
        ) = text.replace(SPACE, " ").trim().let { if (it.length > most) it.take(most) + "…" else it }

        private fun words(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toList()

        private fun wanted(text: String): Set<String> {
            val all = words(text)
            val pairs = all.zipWithNext { a, b -> a + b }.filter { it.length >= JOINED_LETTERS }
            return (all.filter { it.length >= LEAST_LETTERS && it !in SMALL } + pairs).toSet()
        }

        private fun fits(
            word: String,
            want: String,
        ) = word == want || (word.startsWith(want) && word.length - want.length <= ENDING) || (want.startsWith(word) && want.length - word.length <= ENDING && word.length > LEAST_LETTERS)

        private fun score(
            text: String,
            wanted: Set<String>,
        ): Int {
            val has = words(text)
            val joined = has.zipWithNext { a, b -> a + b }.toSet()
            return wanted.sumOf { want -> (if (has.any { fits(it, want) }) 1 else 0) + (if (want in joined || (want.length >= JOINED_LETTERS && want in has)) 1 else 0) }
        }
    }
}
