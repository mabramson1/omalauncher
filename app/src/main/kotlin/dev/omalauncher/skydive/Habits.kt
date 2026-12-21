package dev.omalauncher.skydive

internal class Habits(
    private val routes: Routes,
    private val now: () -> Long = System::currentTimeMillis,
    private val learned: (Route) -> Unit = {},
) {
    private class Asked(
        val from: String?,
        var said: String,
        var at: Long,
        var spoiled: Boolean,
    ) {
        val trail = ArrayList<RouteStep>()
        var asksNext = false
        var over = false
        var overAt = 0L
        var replayed: Route? = null
    }

    private var asked: Asked? = null

    private var before: Asked? = null

    val said: String? @Synchronized get() = asked?.said?.takeIf { it.isNotEmpty() }

    @Synchronized
    fun heard(
        text: String,
        front: String?,
        toAQuestion: Boolean = false,
        early: Boolean = true,
    ) {
        val a = asked
        if (a != null && a.said.isEmpty()) {
            a.said = text.trim()
            a.at = now()
            a.spoiled = a.spoiled || toAQuestion
            settle(text, toAQuestion)
            return
        }
        if (a != null && !a.over && a.replayed == null && (!early || (a.trail.isEmpty() && now() - a.at < JOIN_MS))) {
            a.said += " " + text.trim()
            a.at = now()
            return
        }
        if (a != null && !a.over) a.spoiled = true
        before = a
        asked = Asked(front, text.trim(), now(), toAQuestion)
        settle(text, toAQuestion)
    }

    @Synchronized
    fun called(
        front: String?,
        early: Boolean,
    ) {
        val a = asked
        if (a?.over == false) return
        if (a != null && now() - a.overAt < if (early) GOES_ON_MS else GOES_ON_MS / 3) {
            a.over = false
            return
        }
        if (early) {
            a?.spoiled = true
            return
        }
        settle("", false)
        before = asked
        asked = Asked(front, "", now(), spoiled = false)
    }

    @Synchronized
    fun did(step: RouteStep?) {
        val a = asked ?: return
        if (a.asksNext) return
        if (step == null || a.trail.size >= MAX_TRAIL) a.spoiled = true else a.trail += step
    }

    val recording: Boolean @Synchronized get() = asked?.let { !it.spoiled && !it.asksNext } == true

    @Synchronized
    fun askedFirst() {
        asked?.asksNext = true
    }

    @Synchronized
    fun spoil() {
        asked?.spoiled = true
    }

    @Synchronized
    fun turnOver() {
        asked?.let {
            it.over = true
            it.overAt = now()
        }
    }

    @Synchronized
    fun replayed(route: Route) {
        asked?.replayed = route
        asked?.spoiled = true
    }

    @Synchronized
    fun end() {
        settle("", false)
        before = asked
        asked = null
        settle("", false)
    }

    @Synchronized
    fun reset() {
        asked = null
        before = null
    }

    private fun settle(
        next: String,
        openQuestion: Boolean,
    ) {
        val a = before ?: return
        before = null
        if (Routes.corrects(next)) {
            a.replayed?.let(routes::forget)
            return
        }
        if (a.spoiled || !a.over || openQuestion) return
        if (a.trail.size == 1 && a.trail[0].sight == null && Instant.read(a.said) != null) return
        Routes.make(a.said, a.trail, a.from, a.asksNext)?.let {
            routes.learn(it)
            learned(it)
        }
    }

    companion object {
        fun leavesItOpen(reply: String): Boolean = reply.trim().endsWith("?") && !ELSE.containsMatchIn(reply)

        private val ELSE = Regex("(anything|something|what) else|what('s| is)? next|need (anything|more)", RegexOption.IGNORE_CASE)
        private const val JOIN_MS = 2_500L
        private const val GOES_ON_MS = 6_000L
        private const val MAX_TRAIL = 40
    }
}
