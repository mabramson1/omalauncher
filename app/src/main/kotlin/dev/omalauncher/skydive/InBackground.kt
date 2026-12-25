package dev.omalauncher.skydive

internal sealed interface InBackground {
    data class Work(
        val goal: String,
    ) : InBackground

    data object Stop : InBackground

    data object Show : InBackground

    companion object {
        fun read(said: String): InBackground? {
            val text = said.replace('’', '\'').replace(SPACE, " ").trim()
            if (!NAMED.containsMatchIn(text)) return null
            val asked = text.replaceFirst(POLITE, "")
            if (STOPS.containsMatchIn(asked)) return Stop
            if (SHOWS.containsMatchIn(asked)) return Show
            if (QUESTION.containsMatchIn(asked) || !BEHIND.containsMatchIn(text)) return null
            val left = asked.replace(WHOLE, " ").replace(SPACE, " ").replace(BEFORE_MARK, "$1").trim(' ', ',', '.', '!', ':', ';', '-', '–')
            val goal = left.replaceFirst(POLITE, "").trim(' ', ',', '.', '!', ':', ';')
            return Work(if (goal.none(Char::isLetterOrDigit) || THAT.matches(goal.trimEnd('?'))) "" else goal)
        }

        private val SPACE = Regex("\\s+")
        private val BEFORE_MARK = Regex("\\s+([,.!?:;])")
        private const val PLACE = "(?:in|on|to) (?:the |your |my |a )?(?:back ?ground|hidden screen|second screen)"
        private val NAMED = Regex("\\bback ?ground\\b|\\b(?:hidden|second) screen\\b", RegexOption.IGNORE_CASE)
        private val BEHIND = Regex("\\b$PLACE\\b", RegexOption.IGNORE_CASE)
        private val WHOLE = Regex("\\b(?:(?:do|run|handle|try|continue|finish|move|put|send|take) (?:this|that|it|these|them)(?: for me)? |(?:work|go|carry|keep going) (?:on (?:this |that |it )?)?)?$PLACE\\b(?: for me)?(?: please)?", RegexOption.IGNORE_CASE)
        private val POLITE = Regex("^(?:(?:can|could|would|will) you |please |just |now |and |then |so |ok(?:ay)?,? |hey |go ahead and |i (?:want|need) you to |i'd like you to )+", RegexOption.IGNORE_CASE)
        private const val JOB = "(?:hidden screen|second screen|back ?ground (?:task|job|work|one|thing|screen))"
        private const val GOING = "(?:(?:everything|anything|it|that|this|(?:the |that |your |my )?(?:tasks?|jobs?|work|things?)|working|what(?:ever)?(?:'s| is| you(?:'re| are)?| it's)?(?: (?:doing|working on|running|going on|up to))?|doing (?:it|that|this|things?))\\s+)?"
        private const val THERE = "(?:in |on )?(?:the |your |my |that |this )?(?:$JOB|back ?ground)\\W*$"
        private val STOPS = Regex("^(?:stop|cancel|end|quit|kill|forget|abort|pause)\\s+$GOING$THERE", RegexOption.IGNORE_CASE)
        private val SHOWS = Regex("^(?:show(?: me)?|open|let me see|see|look at|check on|check)\\s+$GOING$THERE|^(?:what|how)\\b.*\\b(?:$JOB|(?:you(?:'re| are)?|is it|it'?s) (?:doing |working |going )*(?:on )?in the back ?ground)\\b", RegexOption.IGNORE_CASE)
        private val QUESTION = Regex("^(?:what|who|whose|why|how|when|where|which|is|are|was|were|am|do(?= (?:i|you|we|they)\\b)|does|did|has|have)\\b", RegexOption.IGNORE_CASE)
        private val THAT = Regex("(?:(?:do|run|handle|finish|continue|keep doing|carry on(?: with)?|go on(?: with)?|keep going(?: with)?|move|put|take|work on)\\s*)?(?:this|that|it|these|them|the rest|the same)?(?: thing| task)?(?: for me)?", RegexOption.IGNORE_CASE)
    }
}
