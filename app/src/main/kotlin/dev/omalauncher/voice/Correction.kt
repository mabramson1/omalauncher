package dev.omalauncher.voice

internal object Correction {
    private val MARKS = Regex("[^\\p{L}\\p{N}' ]")
    private val SPACE = Regex("\\s+")
    private val LEAD = Regex("^(?:(?:oh|um|uh|hey|ok|okay|oops|whoops|well) )+")
    private val THANKS = Regex("^no(?:pe)? (?:thanks|thank you|that's (?:ok|okay|fine|all|it)|it's (?:ok|okay|fine)|need|problem|worries|don't)\\b.*")
    private val CORRECTS =
        Regex(
            "^(?:(?:no|nope|nah|wait|sorry|actually|hold on) )+(?:i (?:mean|meant|said|want(?:ed)?|asked)|not|the|make|it's|it was|that's|to|for|in|at|on|with|[\\p{L}\\p{N}']+ not|\\S.*\\bnot\\b).*|" +
                "^i (?:mean|meant) .+|^i said \\S.*\\bnot\\b.*|^(?:that's|that is|this is|it's) not (?:what|who|where|the one|right|it)\\b.*|^(?:scratch that|correction|wrong \\w+|you (?:got|heard) (?:that|it|me) wrong|you misheard)\\b.*|" +
                "^(?:make|change) (?:that|it) (?:to )?.+|^not \\S.+|^actually .+",
        )

    const val LATELY_MS = 90_000L

    fun forTheHands(
        said: String,
        handsAt: Long,
        omaAt: Long,
        now: Long,
    ): Boolean? = if (corrects(said)) handsAt > omaAt && now - handsAt < LATELY_MS else null

    fun corrects(said: String): Boolean {
        val plain = said.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim().replaceFirst(LEAD, "")
        return !THANKS.matches(plain) && CORRECTS.matches(plain)
    }
}
