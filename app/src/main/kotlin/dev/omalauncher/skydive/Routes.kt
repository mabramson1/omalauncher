package dev.omalauncher.skydive

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RouteStep(
    val words: List<String>,
    val was: Boolean? = null,
    val sight: String? = null,
)

data class Route(
    val ask: String,
    val example: String,
    val from: String?,
    val steps: List<RouteStep>,
    val worked: Int = 0,
    val failed: Int = 0,
    val more: Boolean = false,
    val taught: Boolean = false,
) {
    val runsAlone: Boolean get() = taught && '{' !in ask

    val endsOpen: Boolean get() = ask.endsWith("}")

    val shown: String get() = steps.joinToString(", ") { s -> s.words.filterIndexed { i, w -> i == 0 || w != "text" }.joinToString(" ") }
}

class Routes(
    private val file: File,
) {
    class Match(
        val route: Route,
        val steps: List<RouteStep>,
    )

    private var kept: MutableList<Route>? = null

    var changes by mutableIntStateOf(0)
        private set

    @Synchronized
    fun all(): List<Route> = loaded().toList()

    fun alone(): List<Route> = all().filter { it.runsAlone }

    fun named(name: String): Route? = alone().lastOrNull { it.example.equals(name.trim(), ignoreCase = true) }

    @Synchronized
    fun learn(route: Route) {
        val list = loaded()
        list.removeAll { it.ask == route.ask && it.from == route.from }
        list += route
        while (list.size > MAX_ROUTES) list.removeAt(0)
        save()
    }

    fun teach(
        name: String,
        shown: List<RouteStep>,
    ): Boolean {
        val ask = Instant.plain(name)
        if (ask.isEmpty() || shown.isEmpty()) return false
        learn((make(name, shown, null) ?: Route(ask, name.trim(), null, tidy(shown))).copy(example = name.trim(), from = null, taught = true))
        return true
    }

    @Synchronized
    fun ran(
        route: Route,
        well: Boolean,
    ) {
        val list = loaded()
        val at = list.indexOfFirst { it.ask == route.ask && it.from == route.from }
        if (at < 0) return
        val old = list.removeAt(at)
        if (well) list += old.copy(worked = old.worked + 1, failed = 0) else if (old.taught || old.failed + 1 < MAX_FAILS) list.add(at, old.copy(failed = old.failed + 1))
        save()
    }

    @Synchronized
    fun forget(route: Route) {
        if (loaded().removeAll { it.ask == route.ask && it.from == route.from }) save()
    }

    @Synchronized
    fun clear() {
        loaded().clear()
        save()
    }

    @Synchronized
    fun match(
        said: String,
        front: String?,
    ): Match? {
        val text = Instant.plain(said)
        if (text.isEmpty()) return null
        val usable = loaded().filter { it.from == null || it.from == front }
        val asked = text.replace(DO, "")
        if (asked != text) usable.lastOrNull { it.taught && SLOT !in it.ask && compact(it.ask.replace(OWN, "")) == compact(asked) }?.let { return Match(it, it.steps) }
        usable.lastOrNull { SLOT !in it.ask && compact(it.ask) == compact(text) }?.let { return Match(it, it.steps) }
        return usable.filter { SLOT in it.ask }.sortedByDescending { it.ask.length }.firstNotNullOfOrNull { route ->
            pattern(route.ask).matchEntire(text)?.let { m ->
                val values = m.groupValues.drop(1).map { it.trim() }
                if (values.any { it.isEmpty() || it.split(' ').size > MAX_SLOT_WORDS }) return@let null
                Match(route, route.steps.map { s -> s.copy(words = s.words.map { w -> filled(w, values, said) }) })
            }
        }
    }

    private fun filled(
        word: String,
        values: List<String>,
        said: String,
    ): String {
        val n = SLOT.matchEntire(word)?.groupValues?.get(1)?.toInt() ?: return word
        val value = values.getOrNull(n - 1) ?: return word
        return Regex(value.split(' ').joinToString("[^\\p{L}\\p{N}]+") { Regex.escape(it) }, RegexOption.IGNORE_CASE).find(said)?.value ?: value
    }

    private fun loaded(): MutableList<Route> =
        kept ?: (
            runCatching {
                val all = JSONArray(file.readText())
                (0 until all.length()).map { read(all.getJSONObject(it)) }.toMutableList()
            }.getOrDefault(mutableListOf())
        ).also { kept = it }

    private fun save() {
        val all = JSONArray()
        for (r in loaded()) all.put(write(r))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        runCatching {
            tmp.writeText(all.toString())
            tmp.renameTo(file)
        }
        changes++
    }

    companion object {
        fun make(
            request: String,
            trail: List<RouteStep>,
            from: String?,
            more: Boolean = false,
        ): Route? {
            var ask = Instant.plain(request)
            val said = ask
            if (ask.split(' ').size !in MIN_WORDS..MAX_WORDS) return null
            val steps = tidy(trail)
            if (steps.isEmpty() || steps.size > MAX_STEPS) return null
            val values = ArrayList<String>()
            for (s in steps) {
                if (s.words[0] !in TYPING) continue
                val value = Instant.plain(s.words.last())
                if (value.isEmpty() || value == said) return null
                if (value in values) continue
                val at = Regex("(^| )${Regex.escape(value)}( |$)").find(ask) ?: return null
                values += value
                ask = ask.replaceRange(at.range, at.groupValues[1] + "{${values.size}}" + at.groupValues[2])
            }
            if (NEIGHBORS.containsMatchIn(ask) || ask.replace(SLOT, "").isBlank() || VAGUE.containsMatchIn(ask)) return null
            ask = renumbered(ask, values)
            val told =
                steps.map { s ->
                    s.copy(
                        words =
                            s.words.mapIndexed { i, w ->
                                val plain = Instant.plain(w)
                                val typed = i == s.words.lastIndex && s.words[0] in TYPING
                                val slot = values.indexOfFirst { v -> plain == v || (!typed && i > 0 && Regex("(^| )${Regex.escape(v)}( |$)").containsMatchIn(plain)) }
                                when {
                                    i == 0 || s.sight != null -> w
                                    slot >= 0 -> "{${slot + 1}}"
                                    s.words[0] in LABELLED && w !in KEYWORDS && !stable(w, said) -> return null
                                    else -> w
                                }
                            },
                    )
                }
            return Route(ask, if (values.isEmpty()) request.trim() else ask.replace(SLOT, "…"), from.takeUnless { steps[0].words[0] in STARTS }, told, more = more)
        }

        private fun renumbered(
            ask: String,
            values: MutableList<String>,
        ): String {
            val order = SLOT.findAll(ask).map { it.groupValues[1].toInt() }.toList()
            val sorted = order.map { values[it - 1] }
            values.clear()
            values += sorted
            var n = 0
            return ask.replace(SLOT) { "{${++n}}" }
        }

        fun corrects(said: String): Boolean = CORRECTS.containsMatchIn(said)

        private fun stable(
            label: String,
            said: String,
        ): Boolean {
            val plain = Instant.plain(label)
            if (plain.isNotEmpty() && " $plain " in " $said ") return true
            return plain.isNotEmpty() && plain.split(' ').size <= STABLE_WORDS && plain.none { it.isDigit() }
        }

        private fun tidy(trail: List<RouteStep>): List<RouteStep> {
            val out = ArrayList<RouteStep>()
            for (s in trail) {
                val last = out.lastOrNull()
                when {
                    s.words == listOf("back") && last != null && last.words[0] in setOf("tap", "open") -> out.removeAt(out.lastIndex)
                    s.words[0] == "tap" && s.words.size == 3 && last?.words?.get(0) == "scroll" -> {
                        while (out.lastOrNull()?.words?.get(0) == "scroll") out.removeAt(out.lastIndex)
                        out += RouteStep(listOf("scroll", "to", s.words[2]))
                        out += s
                    }
                    else -> out += s
                }
            }
            return out
        }

        private fun pattern(ask: String): Regex {
            val parts = ask.split(SLOT)
            return Regex(parts.withIndex().joinToString("(.+?)") { (i, p) -> (if (i > 0 && p.startsWith(" ")) " " else "") + loose(p.trim()) + if (i < parts.lastIndex && p.endsWith(" ")) " " else "" })
        }

        private fun loose(text: String) = compact(text).map { Regex.escape(it.toString()) }.joinToString(" ?")

        private fun compact(text: String) = text.replace(" ", "")

        private fun read(o: JSONObject): Route {
            val steps = o.getJSONArray("steps")
            return Route(
                o.getString("ask"),
                o.getString("example"),
                o.optString("from").ifEmpty { null },
                (0 until steps.length()).map { i ->
                    val s = steps.getJSONObject(i)
                    val words = s.getJSONArray("do")
                    RouteStep((0 until words.length()).map(words::getString), if (s.has("was")) s.getBoolean("was") else null, s.optString("sight").ifEmpty { null })
                },
                o.optInt("worked"),
                o.optInt("failed"),
                o.optBoolean("more"),
                o.optBoolean("taught"),
            )
        }

        private fun write(r: Route): JSONObject {
            val steps = JSONArray()
            for (s in r.steps) {
                steps.put(
                    JSONObject().put("do", JSONArray(s.words)).also { o ->
                        s.was?.let { o.put("was", it) }
                        s.sight?.let { o.put("sight", it) }
                    },
                )
            }
            return JSONObject().put("ask", r.ask).put("example", r.example).put("steps", steps).put("worked", r.worked).put("failed", r.failed).put("more", r.more).put("taught", r.taught).also { if (r.from != null) it.put("from", r.from) }
        }

        private val OWN = Regex("^(?:my|the) ")
        private val DO = Regex("^(?:do|run|start|play|repeat) (?:my |the )?")
        private val SLOT = Regex("\\{(\\d)\\}")
        private val NEIGHBORS = Regex("\\{\\d\\} \\{\\d\\}")
        private val TYPING = setOf("type", "fill")
        private val LABELLED = setOf("tap", "hold", "type", "fill", "set", "wait", "scroll")
        private val KEYWORDS = setOf("text", "to", "up", "down", "left", "right")
        private val STARTS = setOf("open", "home", "run")
        private val CORRECTS = Regex("^\\W*(no|nope|nah|wrong|not (that|there|this|what)|that's (not|wrong)|that isn't|undo|stop|wait|cancel|go back|oops|never mind|nevermind|i (said|meant))\\b", RegexOption.IGNORE_CASE)
        private val VAGUE =
            Regex("\\b(it|that|this|these|those|them|him|her|one|ones|same|other|another|first|second|third|last|latest|newest|recent|unread|top|random|some|any|something|anything|someone|whatever|more|else)\\b")
        private const val MIN_WORDS = 2
        private const val MAX_WORDS = 20
        private const val MAX_STEPS = 25
        private const val MAX_SLOT_WORDS = 15
        private const val STABLE_WORDS = 5
        private const val MAX_ROUTES = 200
        private const val MAX_FAILS = 2
    }
}
