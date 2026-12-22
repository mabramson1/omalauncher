package dev.omalauncher.voice

internal object SpokenStop {
    @Volatile private var ownCall: Regex? = null

    @Volatile private var ownName: Regex? = null

    fun answersTo(phrase: String?) {
        val name = phrase?.removePrefix("hey ")?.removePrefix("okay ")
        ownCall = name?.let { Regex("^\\W*(?:(?:hey|hay|hi|ok|okay)\\W+)?${spelled(it)}(?![\\p{L}\\p{N}'])$PAUSE", RegexOption.IGNORE_CASE) }
        ownName = name?.let { Regex(" ${spelled(it)}$", RegexOption.IGNORE_CASE) }
    }

    private fun spelled(name: String) = name.split(' ').joinToString("[\\s,.!?…-]+", transform = Regex::escape)

    fun matches(said: String): Boolean = plain(said).let { STOP.matches(it) || SOFT.matches(it) }

    fun firm(said: String): Boolean = STOP.matches(plain(said))

    fun sounds(said: String): Boolean = firm(said) || NEARLY.matches(words(said))

    fun hushes(said: String): Boolean = HUSH.matches(plain(said))

    fun unnamed(said: String): String = (ownCall?.let { said.replaceFirst(it, "") } ?: said).replaceFirst(CALLED, "").replaceFirst(NAMED, "").trimStart()

    fun afterTheCall(
        said: String,
        names: List<String> = emptyList(),
    ): String? {
        val call = CALL.find(said) ?: names.firstNotNullOfOrNull { Regex("(?<![\\p{L}\\p{N}'])${spelled(it)}(?![\\p{L}\\p{N}'])$PAUSE", RegexOption.IGNORE_CASE).find(said) }
        return call?.let { said.substring(it.range.last + 1).trimStart() }
    }

    fun calls(
        said: String,
        names: List<String> = emptyList(),
    ): Boolean = afterTheCall(said, names)?.let { rest -> said.trimEnd().length - rest.trimEnd().length <= CALL_LETTERS + (names.maxOfOrNull { it.length } ?: 0) } == true

    fun callsLive(said: String): Boolean = LIVE_CALL.containsMatchIn(said)

    fun withoutLiveCall(said: String): String = said.replaceFirst(LIVE_CALL, "").trimStart()

    fun mentions(said: String): Boolean = MENTIONED.containsMatchIn(said)

    fun names(heard: List<String>): List<String> =
        heard.filter { afterTheCall(it) == null }.map { it.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim() }
            .filter { it.count(Char::isLetter) >= NAME_LETTERS && it.count { c -> c == ' ' } < NAME_WORDS }.distinct()

    private fun plain(said: String): String =
        words(unnamed(said)).replace(LAST_NAME, "").let { t -> ownName?.let { t.replace(it, "") } ?: t }.trim()

    private fun words(said: String): String = said.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim()

    private val MENTIONED = Regex("\\bstop\\b", RegexOption.IGNORE_CASE)
    private const val NAME_LETTERS = 5
    private const val CALL_LETTERS = 14
    private const val NAME_WORDS = 3
    private const val GREETING = "(?:hey|hay|hi|ok|okay|o\\.?k\\.?)\\W*"
    private const val OMA = "elma|omas?|oma's|omar|omer|ohma|oh ma|o ma|omma|uma|alma|homa"
    private const val ONE_WORD = "he?oma|hey?oma|haoma|hayoma|hi?y?oma|highoma|hajoma|haima|hiama|ioma|ayoma|helma|okoma"
    private const val PAUSE = "[\\s,.!?…-]*"
    private val CALLED =
        Regex("^\\W*(?:$GREETING(?:$OMA|oh my|o my|computer)|$ONE_WORD)\\b$PAUSE", RegexOption.IGNORE_CASE)
    private val CALL = Regex("(?<![\\p{L}\\p{N}'])(?:$GREETING(?:$OMA|computer)|$ONE_WORD)\\b$PAUSE", RegexOption.IGNORE_CASE)
    private val LIVE_CALL = Regex("^\\W*(?:(?:hey|hay|hi|high|ok|okay|take)\\W+(?:sky ?d\\w*|sky|skype|guy (?:die|dive|dyes?))\\b|(?:\\w{1,6}\\W+)?sky ?d(?:ive|ye)s?(?=\\W*(?:$|[,.!?])))$PAUSE", RegexOption.IGNORE_CASE)
    private val NAMED = Regex("^\\W*(?:oma|ohma|omma)\\b[\\s,.!?…-]*", RegexOption.IGNORE_CASE)
    private val LAST_NAME = Regex(" (oma|omar|omer|ohma|oh ma|oh my|omma|uma|alma)$")
    private val MARKS = Regex("[^\\p{L}\\p{N}' ]")
    private val SPACE = Regex("\\s+")
    private const val BEFORE = "(?:(?:please|just|no|ok|okay|wait|hey|now|and|can you|could you|you can) )*"
    private const val AFTER =
        "(?: (?:it|that|this|now|please|everything|all of it|there|here|right there|right now|right away|immediately|working|the task|this task|that task|the job|already|" +
            "doing (?:that|this|it)|what you're doing|what you are doing|whatever you're doing|thanks|thank you))*"
    private val STOP = Regex("$BEFORE(?:stop|halt|abort|quit|freeze)(?: (?:stop|halt))*$AFTER")
    private val NEARLY = Regex("(?:(?:hey|they|you|oh?|on|i) )*(?:omas?|oma's|omar|omer|alma|elma|haoma|heyoma|almost|my|must) stop(?:ped)?(?: (?:it|that|now|please))*")
    private val SOFT = Regex("$BEFORE(?:cancel$AFTER|never ?mind(?: that)?|forget (?:it|that|about it)|(?:that's |that is )?enough|don't do (?:it|that))")
    private val HUSH = Regex("$BEFORE(?:stop (?:talking|speaking|reading)|be quiet|quiet|silence|shut up|hush)(?: (?:please|now))*")
}
