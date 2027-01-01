package dev.omalauncher.skydive

internal data class Ongoing(
    val steps: List<List<String>>,
    val everyMs: Long,
    val until: String? = null,
    val changes: Boolean = false,
) {
    sealed interface Ended {
        data object Enough : Ended

        data class Over(
            val why: String,
        ) : Ended

        data class Shown(
            val text: String,
        ) : Ended

        data object Changed : Ended

        data class Asks(
            val label: String,
        ) : Ended
    }

    val told get() = steps.joinToString("; ") { Errand.shown(it) } + ", every ${everyMs / 1000f} s" + until?.let { ", until \"$it\" shows" }.orEmpty() + if (changes) ", until something there changes" else ""

    companion object {
        const val MOST_MS = 30 * 60_000L
        const val USUAL_MS = 4_000L
        private const val LEAST_MS = 500L
        private const val LONGEST_MS = 5 * 60_000L
        val NOTHING = listOf("wait")
        private val UNTIL = Regex("\\s+until\\s+[\"“](.+)[\"”]\\s*$", RegexOption.IGNORE_CASE)
        private val CHANGED = Regex("\\s+until\\s+(?:it |something |anything )?change[sd]?\\W*$", RegexOption.IGNORE_CASE)
        private val PACE = Regex("^(?:every )?(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|seconds)?\\b[:,]?\\s*")
        private val PAUSE = Regex("wait(?: \\d+)?")

        fun read(rest: String): Ongoing? {
            val text = rest.trim()
            val until = UNTIL.find(text)
            val changes = if (until == null) CHANGED.find(text) else null
            val work = ((until ?: changes)?.let { text.substring(0, it.range.first) } ?: text).trim()
            val pace = PACE.find(work)
            val steps = apart(work.substring(pace?.range?.last?.plus(1) ?: 0)).map { if (PAUSE.matches(it)) NOTHING else Errand.stepOf(it) ?: return null }
            if (steps.isEmpty()) return null
            val every = pace?.groupValues?.get(1)?.toFloatOrNull()?.let { (it * 1000).toLong() } ?: USUAL_MS
            return Ongoing(steps, every.coerceIn(LEAST_MS, LONGEST_MS), until?.groupValues?.get(1)?.trim(), changes != null)
        }

        private fun apart(work: String): List<String> {
            val parts = ArrayList<StringBuilder>().apply { add(StringBuilder()) }
            var quoted = false
            for (c in work) {
                if (c == '"') quoted = !quoted
                if (c == ';' && !quoted) parts += StringBuilder() else parts.last().append(c)
            }
            return parts.map { it.toString().trim() }.filter { it.isNotEmpty() }
        }
    }
}

internal class Repeats(
    private val step: suspend (List<String>) -> String?,
    private val shows: suspend (String) -> Boolean,
    private val looks: suspend () -> Int? = { null },
    private val holds: () -> Boolean = { false },
    private val pace: () -> Float = { 1f },
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) {
    suspend fun run(
        o: Ongoing,
        mostMs: Long = Ongoing.MOST_MS,
        leastMs: Long = 0,
    ): Ongoing.Ended {
        val began = now()
        var missed = 0
        var seen: Int? = null
        while (now() - began < mostMs) {
            while (holds()) sleep(HOLD_STEP_MS)
            val from = now()
            if (o.until != null && shows(o.until)) return Ongoing.Ended.Shown(o.until)
            if (o.changes) {
                val look = looks()
                val changed = if (look == null) from - began >= BLIND_MS else seen != null && look != seen
                if (changed && from - began >= leastMs) return Ongoing.Ended.Changed
                if (seen == null) seen = look
            }
            val why = o.steps.firstNotNullOfOrNull { if (it == Ongoing.NOTHING) null else step(it) }
            if (why?.startsWith(Spot.ASKS) == true) return Ongoing.Ended.Asks(why.removePrefix(Spot.ASKS))
            missed = if (why == null) 0 else missed + 1
            if (why != null && missed >= MOST_MISSED) return Ongoing.Ended.Over(why)
            sleep(((o.everyMs / pace()).toLong() - (now() - from)).coerceAtLeast(LEAST_REST_MS))
        }
        return Ongoing.Ended.Enough
    }

    companion object {
        const val BLIND_MS = 3 * 60_000L
        private const val MOST_MISSED = 6
        private const val LEAST_REST_MS = 300L
        private const val HOLD_STEP_MS = 200L
    }
}
