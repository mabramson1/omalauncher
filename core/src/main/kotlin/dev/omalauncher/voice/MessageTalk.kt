package dev.omalauncher.voice

internal class MessageTalk(
    private val canReply: Boolean,
) {
    sealed interface Step {
        data object Read : Step

        data object AskWhat : Step

        data class Confirm(
            val text: String,
        ) : Step

        data class Send(
            val text: String,
        ) : Step

        data object NotSent : Step

        data object End : Step
    }

    private enum class Stage { Offered, Asked, Confirming }

    private var stage = Stage.Offered
    private var text = ""
    private var unclear = 0

    val dictating get() = stage == Stage.Asked

    fun heard(said: String): Step {
        val raw = said.trim()
        val words = raw.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim()
        return when (stage) {
            Stage.Offered -> offered(raw, words)
            Stage.Asked -> if (words.isEmpty() || CANCEL.matches(words)) Step.End else confirm(raw)
            Stage.Confirming -> confirming(raw, words)
        }
    }

    private fun offered(
        raw: String,
        words: String,
    ): Step {
        if (AGAIN.matches(words)) return Step.Read
        if (!canReply || words.isEmpty() || CANCEL.matches(words)) return Step.End
        if (REPLY.matches(words)) {
            stage = Stage.Asked
            return Step.AskWhat
        }
        return WITH_WORDS.matchEntire(raw.trimEnd('.'))?.let { confirm(it.groupValues[1].trim()) } ?: Step.End
    }

    private fun confirm(what: String): Step {
        stage = Stage.Confirming
        unclear = 0
        text = what.replaceFirstChar { it.uppercase() }
        return Step.Confirm(text)
    }

    private fun confirming(
        raw: String,
        words: String,
    ): Step {
        INSTEAD.matchEntire(raw.trimEnd('.'))?.let { return confirm(it.groupValues[1].trim()) }
        if (words.isEmpty() || CANCEL.matches(words) || YesNo.NO.containsMatchIn(words)) return Step.NotSent
        if (SEND.matches(words)) return Step.Send(text)
        return if (unclear++ == 0) Step.Confirm(text) else Step.NotSent
    }

    private companion object {
        val MARKS = Regex("[^\\p{L}\\p{N}' ]")
        val SPACE = Regex("\\s+")
        val AGAIN = Regex("(?:please )?(?:(?:read|say) (?:it|that|this) )?(?:again|once more|one more time)|repeat(?: (?:it|that))?|what(?: was that)?")
        val CANCEL = Regex("(?:no|nope|nah|no thanks|no thank you|not now|later|ignore(?: it| that)?|skip(?: it| that)?|dismiss(?: it)?|stop|cancel|never ?mind|don't(?: reply| send(?: it)?)?|that's (?:fine|ok|okay)|okay|ok)")
        val REPLY = Regex("(?:yes|yeah|yep|sure|please)?(?: ?please)? ?(?:reply|respond|answer|(?:write|text|message)(?: (?:him|her|them))? back)?(?: (?:to )?(?:it|him|her|them|that))?(?: please)?")
        val WITH_WORDS = Regex("(?:(?:yes|yeah|ok|okay|sure|please)[,.]?\\s+)?(?:(?:reply|respond|answer|write|text)(?:\\s+back)?(?:\\s+(?:to\\s+)?(?:him|her|them))?(?:\\s+(?:with|saying|that|and say))*|say|tell\\s+(?:him|her|them))[,:.]?\\s+(.+)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val INSTEAD = Regex("(?:no[,.]?\\s+)?(?:say|make it|change it to|write)[,:.]?\\s+(.+)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val SEND = Regex("(?:yes|yeah|yep|yup|sure|ok|okay|correct|right|perfect|go ahead|do it)?(?: please)?(?: ?send(?: it| that)?)?(?: please)?")
    }
}
