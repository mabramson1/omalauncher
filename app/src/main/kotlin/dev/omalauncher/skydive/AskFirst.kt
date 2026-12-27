package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.splitStep
import dev.omalauncher.voice.YesNo

internal object AskFirst {
    fun risky(words: String): Boolean {
        val text = words.trim()
        if (text.isEmpty() || HARMLESS.containsMatchIn(text)) return false
        val count = text.split(SPACE).size
        return (count <= BUTTON_WORDS && RISKY.containsMatchIn(text)) || (count <= ROW_WORDS && STARTS_RISKY.containsMatchIn(text))
    }

    fun risky(node: ScreenNode): Boolean = node.said.any(::risky) || (node.said.isEmpty() && risky(node.res.replace(NAME_BREAK, " ")))

    fun nameOf(node: ScreenNode): String = node.said.firstOrNull() ?: node.res.replace(NAME_BREAK, " ").trim()

    fun risk(
        step: List<String>,
        view: ScreenView?,
        task: (String) -> List<List<String>>? = { null },
    ): String? {
        val rest = step.drop(1)
        return when (step.firstOrNull()) {
            "tap", "hold" -> pressed(rest, view)
            "swipe", "drag" -> slid(rest, view)
            "enter" -> focused(view) ?: composer(view)
            "key" ->
                when (rest.firstOrNull()?.lowercase()) {
                    "enter" -> focused(view) ?: composer(view)
                    "space" -> focused(view)
                    else -> null
                }
            "do" -> rest.firstNotNullOfOrNull { inner -> splitStep(inner)?.let { risk(it, view, task) } }
            "run" -> rest.joinToString(" ").trim().let { name -> if (task(name).orEmpty().any { replayed(it) }) "run $name" else null }
            else -> null
        }
    }

    fun mayRepeat(trail: List<List<String>>): Boolean {
        val searches = trail.any { step -> step.any(SEARCH::containsMatchIn) }
        return trail.isNotEmpty() &&
            trail.none { step ->
                when (step.firstOrNull()) {
                    "tap", "hold" -> step.drop(1).any(::risky)
                    "enter" -> !searches
                    "key" -> step.getOrNull(1).equals("space", ignoreCase = true) || (step.getOrNull(1).equals("enter", ignoreCase = true) && !searches)
                    "do", "run" -> true
                    else -> false
                }
            }
    }

    private fun replayed(step: List<String>): Boolean =
        when (step.firstOrNull()) {
            "tap", "hold" -> step.drop(1).any(::risky)
            "enter" -> true
            "key" -> step.getOrNull(1)?.lowercase() in PRESSES
            else -> false
        }

    private fun pressed(
        rest: List<String>,
        view: ScreenView?,
    ): String? {
        val nodes = view?.nodes.orEmpty()
        if (rest.size == 2 && rest.all { POINT.matches(it) }) {
            val x = place(rest[0], view?.width ?: return null)
            val y = place(rest[1], view.height)
            return nodes.filter { it.click && x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] }.minByOrNull(::area)?.takeIf(::risky)?.let(::nameOf)
        }
        val target = (if (rest.size == 2 && rest[0] == "text") rest[1] else rest.joinToString(" ")).trim()
        target.toIntOrNull()?.takeIf { rest.size == 1 }?.let { id ->
            return view?.ids?.indexOf(id)?.takeIf { it >= 0 }?.let(nodes::get)?.takeIf(::risky)?.let(::nameOf)
        }
        if (risky(target)) return target
        val hits = nodes.filter { n -> n.said.any { it.equals(target, true) } }.ifEmpty { nodes.filter { n -> n.said.any { it.contains(target, true) } } }
        return hits.firstOrNull(::risky)?.let(::nameOf)
    }

    private fun slid(
        rest: List<String>,
        view: ScreenView?,
    ): String? {
        if (view == null || rest.size < 4 || !POINT.matches(rest[0]) || !POINT.matches(rest[1])) return null
        val x = place(rest[0], view.width)
        val y = place(rest[1], view.height)
        return view.nodes.filter { x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] && area(it) < view.width.toLong() * view.height / BIG && it.said.any(SLIDES::containsMatchIn) }.minByOrNull(::area)?.let(::nameOf)
    }

    private fun focused(view: ScreenView?): String? = view?.nodes?.firstOrNull { it.focused && !it.edit && risky(it) }?.let(::nameOf)

    private fun composer(view: ScreenView?): String? {
        val field = view?.nodes?.firstOrNull { it.edit && it.focused } ?: return null
        val about = (field.said + field.res.replace(NAME_BREAK, " ")).joinToString(" ")
        val sends = view.nodes.any { it.click && !it.edit && risky(it) }
        return if (!SEARCH.containsMatchIn(about) && (COMPOSER.containsMatchIn(about) || sends)) "send what's typed" else null
    }

    fun place(
        s: String,
        of: Int,
    ): Int = (if (s.endsWith("%")) (s.dropLast(1).toFloatOrNull() ?: 0f) / 100f * of else s.toFloatOrNull() ?: 0f).toInt()

    private fun area(n: ScreenNode) = (n.bounds[2] - n.bounds[0]).toLong() * (n.bounds[3] - n.bounds[1])

    fun saidYes(text: String): Boolean {
        val said = text.replace(COMPLAINT, " ").trim()
        if (said.isEmpty()) return COMPLAINT.containsMatchIn(text)
        if (ASKS_BACK.containsMatchIn(said)) return false
        if (STARTS_YES.containsMatchIn(said)) return !TURNS.containsMatchIn(said.replaceFirst(STARTS_YES, " "))
        return !AGAINST.containsMatchIn(said) && (YesNo.YES.containsMatchIn(said) || ALSO_YES.containsMatchIn(said))
    }

    fun saidNo(text: String): Boolean = !COMPLAINT.containsMatchIn(text) && !FINE.containsMatchIn(text) && (YesNo.NO.containsMatchIn(text) || STARTS_NO.containsMatchIn(text))

    private val PRESSES = setOf("enter", "space")
    val POINT = Regex("^\\d+(\\.\\d+)?%?$")
    private const val BUTTON_WORDS = 4
    private const val BIG = 4
    private const val ROW_WORDS = 6
    private val SPACE = Regex("\\s+")
    private val NAME_BREAK = Regex("[_\\-./:]+|(?<=[a-z])(?=[A-Z])")
    private const val VERBS =
        "send|post|publish|tweet|repost|delete|remove|erase|wipe|discard|pay|purchase|buy|checkout|check out|confirm|uninstall|transfer|withdraw|deposit|donate|" +
            "subscribe|unsubscribe|submit|place order|place your order|order now|book|reserve|call|video call|voice call|dial|block|report|factory reset|reset|sign out|log out|deactivate|install|accept|agree"
    private val RISKY = Regex("\\b($VERBS|order)\\b", RegexOption.IGNORE_CASE)
    private val STARTS_RISKY = Regex("^\\W*($VERBS)\\b", RegexOption.IGNORE_CASE)
    private val SLIDES = Regex("\\b(?:slide|swipe|drag)\\b.*\\b(?:$VERBS|order|request|start|end|power off|turn off|unlock)\\b", RegexOption.IGNORE_CASE)
    private val HARMLESS =
        Regex(
            "\\b((?:proceed|continue|go) to (?:checkout|check out|payment)|checkout|check out|(?:view|review|edit|track|start|change|reopen) (?:your |my |an? )?order|add to order|remove (?:from|filter|item)|accept (?:all )?cookies|accept all|order (history|details|status|summary)|sort order|your orders?|call (log|history|settings)|missed call|recent calls?|post office|remove ads|" +
                "report (card|summary)|book (club|title|review)s?|undo (send|delete)|don't (send|delete|post|remove)|send feedback|block(ed)? (list|numbers|caller id)|reset (zoom|view))\\b",
            RegexOption.IGNORE_CASE,
        )
    private val COMPOSER = Regex("\\b(message|text message|sms|chat|reply|comment|compose|tweet|post|caption|what's happening|say something|write)\\b", RegexOption.IGNORE_CASE)
    private val SEARCH = Regex("\\b(search|find|address|url|website|web address|go to|filter|where to)\\b", RegexOption.IGNORE_CASE)
    private val AGAINST = Regex("\\b(no|nope|nah|not|don'?t|don’t|do not|never|wait|stop|cancel|hold on|instead|change|actually|isn'?t|isn’t)\\b", RegexOption.IGNORE_CASE)
    private val COMPLAINT =
        Regex(
            "\\b(?:and |so |please |just )*(?:(?:stop|quit|don'?t|don’t|do not|no need to|you don'?t (?:have|need) to|you don’t (?:have|need) to) (?:keep )?ask(?:ing)?(?: me)?(?: (?:again|that|every time|each time|anymore|any more|for permission|if it'?s ok(?:ay)?))*)\\b",
            RegexOption.IGNORE_CASE,
        )
    private val FINE = Regex("^\\W*(?:no problem|no worries|not a problem|why not|no objections?)\\b", RegexOption.IGNORE_CASE)
    private val STARTS_YES =
        Regex(
            "^\\W*(?:(?:i (?:already |just )?(?:said|told you) (?:yes|ok|okay)|i (?:already |just )?approved?(?: it| that)?|yes|yeah|yep|yup|yah|sure|ok|okay|absolutely|definitely|of course|certainly|go ahead|do it|go for it|please do|correct|" +
                "approved?|allowed|allow it|that'?s fine|that’s fine|fine|sounds good|no problem|no worries|why not|already)\\b[\\s,.!]*)+",
            RegexOption.IGNORE_CASE,
        )
    private val TURNS = Regex("\\b(?:no|nope|not|don'?t|don’t|do not|never|wait|stop|cancel|hold on|but|instead|change|actually|first|unless|only if)\\b", RegexOption.IGNORE_CASE)
    private val ASKS_BACK = Regex("\\?|\\b(?:how much|how many|how long|what|which|when|who|where)\\b", RegexOption.IGNORE_CASE)
    private val ALSO_YES = Regex("^\\W*(send it|send|post it|pay|pay it|buy it|order it|place it|delete it|remove it|call them|book it|confirm|confirmed|yup|correct|right|exactly|absolutely|definitely|looks good|perfect|go for it|please)\\b", RegexOption.IGNORE_CASE)
    private val STARTS_NO = Regex("^\\W*(no|nope|nah|don'?t|don’t|do not|never|stop|cancel|wait|hold on|not yet)\\b", RegexOption.IGNORE_CASE)
}
