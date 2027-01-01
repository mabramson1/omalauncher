package dev.omalauncher.voice

import dev.omalauncher.skydive.Instant

internal object Route {
    fun onScreen(
        said: String,
        apps: List<String> = emptyList(),
    ): Boolean {
        val plain = said.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim()
        val asked = plain.replaceFirst(POLITE, "")
        if (asked.split(' ').size < FEWEST_WORDS || LATER.containsMatchIn(asked)) return false
        if (VoiceSession.live(said)) return true
        if (QUESTION.containsMatchIn(asked) || DESK.containsMatchIn(asked)) return false
        return ACTS.containsMatchIn(asked) || PLAYS.containsMatchIn(asked) || PLACE.containsMatchIn(asked) || apps.any { names(asked, it.lowercase()) }
    }

    fun quickFirst(
        said: String,
        apps: List<String> = emptyList(),
    ): Boolean {
        val asked = said.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim().replaceFirst(POLITE, "")
        if (asked.isEmpty() || LATER.containsMatchIn(asked) || toOma(said) != null) return false
        return onScreen(said, apps) || Instant.read(said) != null || (asked.split(' ').size >= FEWEST_WORDS && !WORK.containsMatchIn(asked))
    }

    fun typed(
        text: String,
        apps: List<String>,
    ): Boolean = !SHELL.containsMatchIn(text.replace(LINK, " ")) && onScreen(text, apps)

    private fun names(
        asked: String,
        app: String,
    ): Boolean {
        val first = app.substringBefore(' ')
        return listOf(app, first).any { name -> (name == app || (name.length > SHORTEST_APP && name !in MAKERS)) && BEFORE_APP.any { " $asked ".contains(" $it $name ") } }
    }

    fun onlyAsks(said: String): Boolean {
        val plain = said.lowercase().replace('’', '\'').replace(MARKS, " ").replace(SPACE, " ").trim()
        return QUESTION.containsMatchIn(plain.replaceFirst(POLITE, "")) && !onScreen(said)
    }

    fun asksAside(said: String): Boolean = onlyAsks(said) && !followsUp(said) && toOma(said) == null && !WORK.containsMatchIn(said.lowercase())

    fun followsUp(said: String): Boolean = FOLLOWS.containsMatchIn(said)

    fun toOma(said: String): String? =
        OMA.find(said)?.let { m ->
            said.substring(m.range.last + 1).trim().trimEnd('.', '!', ' ').ifEmpty { if (HANDS_ON.containsMatchIn(m.value)) CARRY_ON else "" }
        }

    private const val FEWEST_WORDS = 2
    private const val SHORTEST_APP = 3
    private val BEFORE_APP = listOf("in", "on", "with", "using", "from", "my", "to", "of", "through")
    private val MAKERS = setOf("google", "samsung", "microsoft", "android", "galaxy", "smart", "super", "home", "phone", "voice", "notes", "calendar", "clock", "weather", "files", "photos")
    private val FOLLOWS = Regex("\\b(?:it|that|this|them|those|these|him|her|one|again|instead|too)\\b", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("[^\\p{L}\\p{N}' ]")
    private val SPACE = Regex("\\s+")
    private val POLITE = Regex("^(?:(?:can|could|would|will) you |please |just |now |and |then |so |ok |okay |hey |go ahead and |go and |let's |i (?:want|need) (?:you )?to |i'd like (?:you )?to |help me )+")
    private val QUESTION = Regex("^(?:what|who|whose|why|how|when|where|which|is|are|was|were|am|do|does|did|should|would|could|can|will|has|have|tell me|explain|teach|proofread|give me|help me think|figure out|come up with)\\b")
    private val DESK =
        Regex(
            "\\b(?:research|summari[sz]e|summary|compare|explain|analy[sz]e|brainstorm|code|script|program|widgets?|terminal|linux|git|github|repo|install|debug|commit|pull request|branch|dotfiles?|project|folder|tests?|build|notes?|spreadsheet|slides?|essay|(?:a|the|my|full) report|" +
                "remind me|remember|translate|calculate|draft|write (?:me )?(?:a|an|up|down|the)|make (?:me )?(?:a|an) (?:list|plan|table|chart|note|document|file)|deep dive)\\b",
        )
    private val WORK =
        Regex(
            "\\b(?:research|brainstorm|code|script|program|widgets?|terminal|linux|git|github|repo|install|debug|commit|pull request|branch|dotfiles?|project|folder|build|notes?|spreadsheet|slides?|essay|(?:a|the|my|full) report|" +
                "remind me|remember|draft|write (?:me )?(?:an?|up|down|the)|make (?:me )?an? (?:list|plan|table|chart|note|document|file)|deep dive)\\b",
        )
    private val LATER = Regex("^(?:tomorrow|tonight|later)\\b|\\b(?:every (?:day|morning|evening|night|hour|week|month|\\w+day)|in (?:an?|\\d+|\\w+) (?:minutes?|hours?|days?)|when(?:ever)? i|each (?:day|morning|week))\\b")
    private val ACTS =
        Regex(
            "^(?:open|launch|put (?:my|the|this|that|it) (?:phone |screen |\\w+ )?(?:in|on|into|to)|apply|leave (?:a|an|this|the)|report this|remove|turn (?:the|my) \\w+ (?:\\w+ ){0,3}(?:up|down|off|on)|connect|disconnect|cancel|unsubscribe|upload|rate|finish|complete|submit|dim|brighten|raise|lower|go through|show me my|show me the|" +
                "make (?:a |an |my )?(?:reservation|booking|payment|appointment|order)|make (?:the|my|this|it) (?:\\w+ ){0,3}(?:bigger|smaller|larger|louder|quieter|brighter|darker|dimmer)|turn (?:my|the|this) (?:\\w+ ){1,3}(?:on|off|up|down)|" +
                "(?:find|get|show) (?:me )?the (?:nearest|closest)|(?:log|sign) me (?:in|out|up|into)|return|unlock|rename|move|crop|record|take (?:a|an|the) (?:\\w+ )?(?:screenshot|selfie|photo|picture|video)|go to|go back|go into|tap|press|click|hit|hold|scroll|swipe|type|enter|fill|play|skip|next|order|book|reserve|buy|add|text|message|send|post|share|like|follow|unfollow|reply|answer|" +
                "delete|archive|clear|close|dismiss|mark|mute|unmute|turn (?:on|off|up|down)|switch|enable|disable|change|set|navigate|get (?:me )?(?:directions|a ride|a car|an uber|a lyft|a table)|take me|" +
                "check (?:me )?(?:out|in)|pay|select|choose|pick|download|update|log (?:in|out)|sign (?:in|up|out)|watch|join|save|copy|paste|zoom|refresh|accept|decline|pull up|bring up|start|resume|pause|call|read me through)\\b",
        )
    private val LINK = Regex("https?://\\S+")
    private val SHELL =
        Regex(
            "[/~`$|<>{}\\\\]|(?:^|\\s)--?[a-z]|\\b\\w+\\.(?:kts?|py|js|ts|sh|json|md|txt|toml|ya?ml|xml|owl|c|cpp|rs|go|java|html|css|csv|log|conf|ini|sql)\\b|" +
                "\\b(?:files?|director(?:y|ies)|logs?|servers?|api|packages?|process(?:es)?|configs?|functions?|class(?:es)?|databases?|docker|ssh|npm|pip|pacman|regex|bugs?|compile|refactor|agents?)\\b",
            RegexOption.IGNORE_CASE,
        )
    private val PLAYS = Regex("^(?:win|beat|solve|clear|pass|finish) (?:this|the|it|me)\\b")
    private val PLACE = Regex("\\b(?:here|on (?:this|the|my) (?:screen|page|phone)|(?:in|on) (?:the |this )?(?:\\w+ )?app|this (?:page|app|video|post|email|message|form|site|menu|screen|level|round|game))$")
    const val CARRY_ON = "Take over from here."
    private val HANDS_ON = Regex("\\b(?:hand|give|pass|send)\\b", RegexOption.IGNORE_CASE)
    private const val LEAD_IN = "^\\W*(?:(?:can you|could you|please|just|now|ok|okay|oma)\\W+)*"
    private const val REST = "\\b[\\s,.!?…-]*(?:(?:to|and|about|with)\\b\\s*)?"
    private val OMA =
        Regex(
            LEAD_IN + "(?:(?:ask|tell|let|have|get|use)\\s+(?:oma|ohma|oh ma|omma)|" +
                "(?:(?:switch|go|change)(?: back)?(?: over)? to|back to|(?:hand|give|pass|send) (?:it|this|that)(?: back| over| on)* to)\\s+(?:omas?|omar|omer|ohma|oh ma|omma|uma|alma|homa))" + REST,
            RegexOption.IGNORE_CASE,
        )
}
