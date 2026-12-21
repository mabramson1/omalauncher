package dev.omalauncher.skydive

import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.splitStep
import org.json.JSONObject

internal class Autopilot private constructor(
    private val rules: List<Rule>,
    private val until: String?,
    private val times: Int,
    private val endsAt: Long,
    private val read: suspend () -> ScreenView?,
    private val picture: suspend () -> Pixels?,
    private val act: suspend (List<String>, ScreenView?) -> String?,
    private val now: () -> Long,
) {
    private class Rule(
        val sees: String,
        val step: List<String>?,
        val at: Pair<Float, Float>?,
        val look: String?,
    ) {
        var did = 0
        var lastAt = Long.MIN_VALUE / 2
    }

    private var failed = 0

    val byText get() = rules.any { it.look == null } || until != null

    val total get() = rules.sumOf { it.did }

    val about get() = rules.joinToString("; ") { "${it.sees} ${it.did}×" }

    suspend fun turn(): String? {
        if (now() >= endsAt) return "the time is up"
        val view = if (byText) read() else null
        if (until != null && view != null && named(view, until) != null) return "\"$until\" is on the screen"
        val seen = if (rules.any { it.look != null }) picture() else null
        for (rule in rules) {
            if (now() - rule.lastAt < AGAIN_MS) continue
            val step = step(rule, view, seen) ?: continue
            rule.lastAt = now()
            val error = act(step, view)
            if (error != null) {
                if (error.startsWith(ASKS)) return error
                if (++failed >= MAX_FAILED) return "it didn't work $failed times in a row: $error"
                return null
            }
            failed = 0
            rule.did++
            return if (total >= times) "it did it $total times" else null
        }
        return null
    }

    private fun step(
        rule: Rule,
        view: ScreenView?,
        seen: Pixels?,
    ): List<String>? {
        if (rule.look != null) {
            val (x, y) = rule.at ?: return null
            val found = Sight.find(seen ?: return null, rule.look, x, y, everywhere = false) ?: return null
            return rule.step ?: listOf("tap", percent(found.x), percent(found.y))
        }
        val id = view?.let { named(it, rule.sees) } ?: return null
        return rule.step ?: listOf("tap", id.toString())
    }

    companion object {
        const val ASKS = "it came to something to ask the user about first: "

        suspend fun start(
            args: JSONObject,
            read: suspend () -> ScreenView?,
            picture: suspend () -> Pixels?,
            act: suspend (List<String>, ScreenView?) -> String?,
            now: () -> Long = System::currentTimeMillis,
        ): Pair<Autopilot?, String> {
            val asked = args.optJSONArray("rules")?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()
            if (asked.isEmpty() || asked.size > MAX_RULES) return null to "rules is a list of 1 to $MAX_RULES things to watch for, each with when and maybe do"
            var seen: Pixels? = null
            val rules =
                asked.map { r ->
                    val sees = r.optString("when").trim()
                    if (sees.isEmpty()) return null to "each rule needs when: a button's text, or a place such as \"50% 85%\""
                    val step = r.optString("do").trim().takeIf { it.isNotEmpty() }?.let { splitStep(it) ?: return null to "quotes don't close in: $it" }
                    if (step != null && step[0] !in STEPS) return null to "do is one step of: ${STEPS.joinToString(", ")}"
                    val at = place(sees) ?: return@map Rule(sees, step, null, null)
                    val p = seen ?: picture()?.also { seen = it } ?: return null to "no picture of the screen"
                    Rule(sees, step, at, Sight.look(p, at.first, at.second) ?: return null to "there's nothing to recognize at $sees: it looks the same all over; give the middle of a button")
                }
            val until = args.optString("until").trim().takeIf { it.isNotEmpty() }
            if ((until != null || rules.any { it.look == null }) && read()?.nodes?.isEmpty() == true) return null to "this app lists no texts, like a game: give places such as \"50% 85%\" in when, and leave until out"
            val minutes = args.optDouble("minutes", MINUTES).takeIf { it.isFinite() }?.coerceIn(0.1, MAX_MINUTES) ?: MINUTES
            val times = args.optInt("times", 0).takeIf { it > 0 } ?: MAX_TIMES
            return Autopilot(rules, until, times.coerceAtMost(MAX_TIMES), now() + (minutes * 60_000).toLong(), read, picture, act, now) to "on"
        }

        fun place(text: String): Pair<Float, Float>? {
            val parts = text.trim().split(Regex("[\\s,]+"))
            if (parts.size != 2 || parts.any { !PERCENT.matches(it) }) return null
            val (x, y) = parts.map { it.dropLast(1).toFloat() / 100 }
            return (x to y).takeIf { x <= 1f && y <= 1f }
        }

        fun percent(part: Float): String = "${(part * 1000).toInt() / 10f}%"

        fun named(
            view: ScreenView,
            text: String,
        ): Int? {
            val want = Instant.plain(text).ifEmpty { return null }
            val nodes = view.nodes.withIndex().filter { !it.value.disabled }
            val hits =
                nodes.filter { (_, n) -> n.said.any { Instant.plain(it) == want } }.ifEmpty {
                    nodes.filter { (_, n) -> n.said.any { s -> Instant.plain(s).let { it.split(' ').size <= FEW_WORDS && " $want " in " $it " } } }
                }
            return (hits.firstOrNull { it.value.click } ?: hits.firstOrNull())?.let { view.ids[it.index] }
        }

        private val PERCENT = Regex("\\d{1,3}(\\.\\d+)?%")
        private val STEPS = listOf("tap", "hold", "back", "scroll", "swipe", "home", "wait")
        private const val FEW_WORDS = 6
        private const val MAX_RULES = 6
        private const val MINUTES = 5.0
        private const val MAX_MINUTES = 60.0
        private const val MAX_TIMES = 1_000
        private const val MAX_FAILED = 5
        private const val AGAIN_MS = 700L
    }
}
