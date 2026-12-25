package dev.omalauncher.skydive

internal class Approvals(
    private val now: () -> Long,
) {
    enum class Kind { Send, Pay, Delete, Call, Other }

    private val until = HashMap<String, Long>()
    private val apps = HashSet<String>()
    private var trusted = false
    private var words = ""
    private var asked: String? = null
    private var askedAt = 0L

    @Synchronized
    fun begin() {
        until.clear()
        apps.clear()
        trusted = false
        words = ""
        asked = null
    }

    @Synchronized
    fun requested(
        said: String,
        fresh: Boolean,
    ) {
        if (fresh) {
            until.clear()
            words = ""
            asked = null
        }
        words = "$words $said".takeLast(KEPT)
    }

    @Synchronized
    fun covers(label: String): Boolean {
        val kind = kindOf(label)
        if (granted(nameOf(label))) return true
        if (kind == Kind.Pay || kind == Kind.Delete) return false
        if (trusted) return true
        return when (kind) {
            Kind.Other -> (FOLLOWS.containsMatchIn(label) && until.keys.any(::granted)) || told(label)
            Kind.Call -> told(label)
            else -> false
        }
    }

    @Synchronized
    fun coversApp(label: String): Boolean = label in apps || names(label)

    @Synchronized
    fun yesToApp(label: String) {
        apps += label
    }

    @Synchronized
    fun asks(label: String) {
        asked = label
        askedAt = now()
    }

    @Synchronized
    fun pressed(label: String) {
        if (kindOf(label) != Kind.Pay && kindOf(label) != Kind.Delete) yes(label)
    }

    fun alike(
        a: String,
        b: String,
    ) = nameOf(a) == nameOf(b)

    @Synchronized
    fun yes(label: String) {
        until[nameOf(label)] = now() + if (kindOf(label) == Kind.Pay) PAY_MS else GRANT_MS
        asked = null
    }

    @Synchronized
    fun answered(
        said: String,
        question: String,
    ) {
        if (AskFirst.saidNo(said) && !AskFirst.saidYes(said)) {
            until.clear()
            asked = null
            return
        }
        if (!AskFirst.saidYes(said)) return
        if (NO_MORE.containsMatchIn(said)) trusted = true
        asked?.takeIf { now() - askedAt < ASKED_MS }?.let { return yes(it) }
        if (question.trim().endsWith("?")) for (would in WOULD.findAll(question)) yes(would.groupValues[1])
    }

    private fun granted(name: String) = (until[name] ?: 0) > now()

    private fun nameOf(label: String): String {
        val kind = kindOf(label)
        return if (kind == Kind.Other) (OTHER.find(label)?.value ?: label).lowercase() else kind.name
    }

    private fun told(label: String): Boolean {
        val verb = OTHER.find(label)?.value ?: KINDS.getValue(Kind.Call).find(label)?.value ?: return false
        return SAME.firstOrNull { it.containsMatchIn(verb) }?.containsMatchIn(words) ?: words.contains(verb.substringBefore(' '), ignoreCase = true)
    }

    private fun names(label: String): Boolean {
        val said = " ${words.lowercase().replace(MARKS, " ")} "
        val app = label.lowercase().replace(MARKS, " ").trim()
        val first = app.substringBefore(' ')
        if (app.length < SHORT) return app.isNotEmpty() && BEFORE_APP.any { " $it $app " in said }
        return " $app " in said || first.length > SHORT && first !in MAKERS && " $first " in said
    }

    companion object {
        private const val GRANT_MS = 5 * 60_000L
        private const val PAY_MS = 2 * 60_000L
        private const val ASKED_MS = 2 * 60_000L
        private const val KEPT = 600
        private const val SHORT = 3
        private val MARKS = Regex("[^\\p{L}\\p{N}]+")
        private val BEFORE_APP = listOf("on", "in", "open", "to", "from", "using", "with")
        private val MAKERS = setOf("google", "samsung", "microsoft", "android", "galaxy", "the")
        private val NO_MORE = Regex("(?:stop|quit|don'?t|don’t|do not|no need to|without) (?:keep )?ask(?:ing)?\\b|(?:don'?t|don’t|do not) (?:have|need) to ask", RegexOption.IGNORE_CASE)
        private val OTHER = Regex("\\b(?:confirm|accept|agree|install|update|block|report|sign out|log out|unsubscribe|submit|deactivate)\\b", RegexOption.IGNORE_CASE)
        private val FOLLOWS = Regex("\\b(?:confirm|accept|agree|submit)\\b", RegexOption.IGNORE_CASE)
        private val WOULD =
            Regex(
                "(?:^|[.!?,;]|\\b(?:should i|shall i|can i|may i|could i|want me to|like me to|me to|ok to|okay to|ready to|safe to|fine to|and|or|then))\\s*(?:(?:just|now|also|really|go ahead and|please|then)\\s+)*" +
                    "((?:pay|purchase|buy|order|place|subscribe|donate|transfer|withdraw|deposit|book|reserve|check ?out|delete|remove|erase|wipe|discard|uninstall|reset|send|post|publish|tweet|repost|share|reply|message|text|call|dial|" +
                    "confirm|accept|agree|install|update|block|report|sign out|log out|unsubscribe|submit|deactivate)\\b(?:\\s+(?:the|your|this|an?|that)?\\s*order\\b)?)",
                RegexOption.IGNORE_CASE,
            )
        private val SAME =
            listOf(
                Regex("\\b(?:sign|log)(?:ging|ing)? (?:me )?out\\b", RegexOption.IGNORE_CASE),
                Regex("\\b(?:call|calls|dial|phone|ring|facetime)\\b", RegexOption.IGNORE_CASE),
                Regex("\\b(?:accept|agree|allow)\\b", RegexOption.IGNORE_CASE),
            )
        private val KINDS =
            mapOf(
                Kind.Pay to Regex("\\b(?:pay|payment|purchase|buy|order|subscribe|donate|transfer|withdraw|deposit|book|reserve|checkout|check out|request (?:a )?ride)\\b", RegexOption.IGNORE_CASE),
                Kind.Delete to Regex("\\b(?:delete|remove|erase|wipe|discard|uninstall|reset)\\b", RegexOption.IGNORE_CASE),
                Kind.Send to Regex("\\b(?:send|post|publish|tweet|repost|share|reply|message|text)\\b", RegexOption.IGNORE_CASE),
                Kind.Call to Regex("\\b(?:call|dial)\\b", RegexOption.IGNORE_CASE),
            )

        fun kindOf(label: String): Kind = KINDS.entries.firstOrNull { it.value.containsMatchIn(label) }?.key ?: Kind.Other
    }
}
