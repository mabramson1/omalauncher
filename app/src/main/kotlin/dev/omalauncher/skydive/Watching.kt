package dev.omalauncher.skydive

internal object Watching {
    private val POLITE = Regex("^(?:(?:can|could|would|will) you |please |just |ok(?:ay)?,? |hey |and |then |i (?:want|need) you to |i'd like you to )+", RegexOption.IGNORE_CASE)
    private const val TELLS = "(?:let me know|tell me|notify me|alert me|ping me|warn me|remind me|give me a (?:shout|heads up))"
    private const val ONCE = "(?:as soon as|when(?:ever)?|once|if)"
    private const val HAPPENS =
        "(?:is|are|'s|'re|gets?|goes|comes?|has|have) (?:\\S.*)?\\S|(?:\\S+ )*(?:arrives?|lands?|leaves|departs|finish(?:es)?|ends|stops|starts ringing|drops?|falls|rises|changes?|moves|replies|answers|responds|writes|texts|posts|scores?|wins|loses|sells out|restocks|shows up|comes? (?:back|in|out|up|on)|goes (?:up|down|live|on sale|below|above|under|over)|gets? \\S+)(?: .*)?"
    private val WATCHED = Regex("^(?:keep an eye on|(?:watch|monitor|track) .+ and $TELLS) ?.+$", RegexOption.IGNORE_CASE)
    private val TOLD = Regex("^$TELLS $ONCE (.+)$", RegexOption.IGNORE_CASE)
    private val EVENT = Regex("^(?:it|he|she|they|there|that|(?:(?:my|the|this|his|her|our|their) )?[\\p{L}\\p{N}'’]+(?: [\\p{L}\\p{N}'’]+){0,4}?) ?(?:$HAPPENS)$", RegexOption.IGNORE_CASE)
    private val ONLY_TIME = Regex("\\b(?:is|are|was|were|'s|opens?|closes?|starts?|begins?|true|right|ok|okay|possible)$", RegexOption.IGNORE_CASE)

    fun read(said: String): String? {
        val whole = said.trim()
        val text = whole.replace('’', '\'').trimEnd('.', '!', '?', ' ').replaceFirst(POLITE, "")
        if (WATCHED.matches(text)) return whole
        val event = TOLD.matchEntire(text)?.groupValues?.get(1) ?: return null
        return whole.takeIf { !ONLY_TIME.containsMatchIn(event) && EVENT.matches(event) }
    }
}
