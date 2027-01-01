package dev.omalauncher.voice

internal object Dictated {
    interface Field {
        fun before(most: Int): String

        fun put(
            words: String,
            cut: Int = 0,
        )

        fun tries(words: String)
    }

    sealed interface Said {
        data class Words(
            val text: String,
        ) : Said

        data class Line(
            val count: Int,
        ) : Said

        data object Undo : Said

        data object Done : Said
    }

    data class Fit(
        val cut: Int,
        val words: String,
    )

    private val COMMAND = Regex("[^\\p{L} ]")
    private val UNDO = setOf("scratch that", "delete that", "undo that", "remove that")
    private val DONE = setOf("stop dictation", "stop dictating", "stop listening", "done dictating", "end dictation")
    private const val OPENS = "([{/@#-–—\"“'‘"
    private const val CLOSES = ".,!?;:)]}…%"
    private const val ENDS = ".!?:\n…"
    private val SMALL =
        ("the a an and but or so then because if when while it he she they we you this that these those is are was were to of for with in on at from by my your his her their our not please as which who where after before also " +
            "tell ask send let just there here how what why can could will would should has have had do does did be been about into than").split(' ').toSet()

    fun read(phrase: String): Said {
        val plain = phrase.lowercase().replace(COMMAND, "").trim()
        return when (plain) {
            "new line", "next line" -> Said.Line(1)
            "new paragraph", "next paragraph" -> Said.Line(2)
            in UNDO -> Said.Undo
            in DONE -> Said.Done
            else -> Said.Words(phrase)
        }
    }

    fun fit(
        before: String,
        phrase: String,
        mine: String?,
    ): Fit {
        val said = phrase.trim()
        if (said.isEmpty()) return Fit(0, "")
        val last = before.lastOrNull()
        val goesOn = before.trimEnd(' ').lastOrNull()?.let { it !in ENDS } == true
        val cut = if (last == '.' && mine != null && before.endsWith(mine) && !before.endsWith("..") && said.first().isLowerCase()) 1 else 0
        val words = if (goesOn && said.substringBefore(' ').trimEnd(',', '.').lowercase() in SMALL) said.replaceFirstChar(Char::lowercaseChar) else said
        val apart = last != null && !last.isWhitespace() && last !in OPENS && words.first() !in CLOSES
        return Fit(cut, if (apart) " $words" else words)
    }
}

internal class Scribe(
    private val field: Dictated.Field,
) {
    private val mine = ArrayDeque<String>()

    fun trying(words: String) = field.tries(Dictated.fit(field.before(READS), words, mine.lastOrNull()).words)

    fun said(phrase: String): Dictated.Said {
        val said = Dictated.read(phrase)
        when (said) {
            is Dictated.Said.Words -> Dictated.fit(field.before(READS), said.text, mine.lastOrNull()).let { put(it.words, it.cut) }
            is Dictated.Said.Line -> put("\n".repeat(said.count))
            Dictated.Said.Undo -> undo()
            Dictated.Said.Done -> field.tries("")
        }
        return said
    }

    fun undo() {
        val last = mine.removeLastOrNull() ?: return field.tries("")
        if (field.before(last.length) == last) field.put("", cut = last.length) else field.tries("")
    }

    private fun put(
        words: String,
        cut: Int = 0,
    ) {
        if (words.isEmpty()) return field.tries("")
        if (cut > 0) mine.removeLastOrNull()?.let { mine += it.dropLast(cut) }
        field.put(words, cut)
        mine += words
        while (mine.size > KEPT) mine.removeFirst()
    }

    private companion object {
        const val READS = 200
        const val KEPT = 50
    }
}
