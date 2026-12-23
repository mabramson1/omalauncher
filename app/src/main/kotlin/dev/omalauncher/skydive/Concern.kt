package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView

internal class Concern(
    val verb: String,
    val text: String? = null,
    val to: String? = null,
    val total: String? = null,
    val asks: String? = null,
) {
    companion object {
        fun of(
            label: String,
            v: ScreenView?,
        ): Concern? {
            if (v == null) return null
            return when (Approvals.kindOf(label)) {
                Approvals.Kind.Send -> {
                    val verb = SENDS.find(label)?.value ?: "send"
                    val text = written(v)?.let(::clean)
                    val to = if (PUBLIC.containsMatchIn(verb)) null else recipient(v)
                    if (text == null && to == null) null else Concern(verb.capital(), text, to)
                }
                Approvals.Kind.Call -> recipient(v)?.let { Concern("Call", to = it) }
                Approvals.Kind.Pay -> if (label.any(Char::isDigit)) null else total(v)?.let { Concern(clean(label).capital(), total = it) }
                else -> question(v)?.let { Concern(clean(label), asks = it) }
            }
        }

        private fun written(v: ScreenView): String? {
            val fields = v.nodes.filter { it.edit && it.text.any(Char::isLetterOrDigit) && !ADDRESSED.containsMatchIn(named(it)) && !NO_MESSAGE.containsMatchIn(named(it)) }
            return (fields.filter { !SUBJECT.containsMatchIn(named(it)) }.ifEmpty { fields }).maxByOrNull { (if (it.focused) 1 else 0) * FOCUS_COUNTS + it.text.length }?.text
        }

        private fun recipient(v: ScreenView): String? {
            val field = v.nodes.firstOrNull { n -> ADDRESSED.containsMatchIn(named(n)) && whoever(n.text, v) }?.text
            val head = v.nodes.filter { !it.edit && !it.role.endsWith("Button") && it.bounds[1] < v.height * HEAD && whoever(it.text, v) }.minWithOrNull(compareBy({ it.bounds[1] / ROW }, { it.bounds[0] }))?.text
            return (field ?: head)?.let(::clean)
        }

        private fun whoever(
            text: String,
            v: ScreenView,
        ): Boolean {
            val name = text.trim()
            return name.length in 2..NAME && (name.any(Char::isLetter) || name.count(Char::isDigit) >= PHONE) && !TIME.matches(name) && !NOBODY.matches(name) && !name.equals(v.app.label, ignoreCase = true)
        }

        private fun total(v: ScreenView): String? {
            val at = v.nodes.indexOfLast { TOTAL.containsMatchIn(it.text) }.takeIf { it >= 0 } ?: return null
            MONEY.find(v.nodes[at].text)?.let { return it.value.trim() }
            val middle = (v.nodes[at].bounds[1] + v.nodes[at].bounds[3]) / 2
            return v.nodes.filter { middle in it.bounds[1]..it.bounds[3] }.firstNotNullOfOrNull { MONEY.find(it.text)?.value?.trim() }
        }

        private fun question(v: ScreenView): String? = v.nodes.firstOrNull { !it.click && !it.edit && it.text.trim().endsWith("?") && it.text.length <= MOST }?.text?.let(::clean)

        private fun named(n: ScreenNode) = (listOf(n.label, n.desc, n.res.replace(BREAK, " "))).joinToString(" ")

        private fun clean(text: String): String {
            val plain = text.replace(MARKS, "'").replace(SPACE, " ").trim()
            return if (plain.length <= MOST) plain else plain.take(MOST).substringBeforeLast(' ') + "…"
        }

        private fun String.capital() = replaceFirstChar(Char::uppercase)

        private const val MOST = 110
        private const val NAME = 40
        private const val PHONE = 7
        private const val ROW = 24
        private const val HEAD = 0.15f
        private const val FOCUS_COUNTS = 100_000
        private val SENDS = Regex("\\b(?:send|post|publish|tweet|repost|share|reply)\\b", RegexOption.IGNORE_CASE)
        private val PUBLIC = Regex("post|publish|tweet", RegexOption.IGNORE_CASE)
        private val ADDRESSED = Regex("(?:^|\\s)(?:to|recipients?)(?:$|\\s)", RegexOption.IGNORE_CASE)
        private val NO_MESSAGE = Regex("\\b(?:search|find|filter|address|url|password|pin|code)\\b", RegexOption.IGNORE_CASE)
        private val SUBJECT = Regex("\\bsubject\\b", RegexOption.IGNORE_CASE)
        private val TIME = Regex("\\d{1,2}[:.]\\d{2}.*")
        private val NOBODY =
            Regex(
                "(?:compose|new (?:message|chat|post|email|conversation)|create post|messages?|chats?|reply|send|back|home|posts?|comments?|edit|cancel|close|done|next|drafts?|inbox|to|cc|bcc|from|subject|search|" +
                    "today|yesterday|online|active.*|last seen.*|typing.*|text message|share|call|dial|keypad|phone|contacts?|recents?)[.…:]?",
                RegexOption.IGNORE_CASE,
            )
        private val TOTAL = Regex("\\btotal\\b", RegexOption.IGNORE_CASE)
        private val MONEY = Regex("(?:[$€£¥₹]|\\b(?:USD|EUR|GBP|CHF)) ?\\d[\\d.,]*|\\d[\\d.,]* ?(?:[€£]|(?:USD|EUR|GBP|CHF)\\b)")
        private val BREAK = Regex("[_\\-./:]+|(?<=[a-z])(?=[A-Z])")
        private val MARKS = Regex("[“”\"()]")
        private val SPACE = Regex("\\s+")
    }
}
