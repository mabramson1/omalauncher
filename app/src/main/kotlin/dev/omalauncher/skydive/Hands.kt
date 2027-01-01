package dev.omalauncher.skydive

import dev.omalauncher.linux.PhoneAnswer
import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.gameCommand
import dev.omalauncher.linux.splitStep
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot

internal class Hands(
    private val commands: () -> ScreenCommands,
    private val control: () -> ScreenControl?,
    private val ask: suspend (String, Boolean) -> JSONObject?,
    private val notesOf: (String) -> List<String> = { emptyList() },
    private val aboutApp: (String) -> String? = { null },
    private val task: (String) -> List<List<String>>? = { null },
    private val draw: suspend (List<Mark>) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val habits: Habits? = null,
    private val frame: (Long) -> Pixels? = { null },
    private val covers: (String) -> Boolean = { false },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    class Played(
        val did: List<String>,
        val stopped: String?,
        val asks: Boolean,
    )

    class Outcome(
        val json: JSONObject,
        val picture: Boolean = false,
        val asks: String? = null,
        val left: List<List<String>> = emptyList(),
    )

    private class Done(
        val step: List<String>,
        val at: Long,
        val byInstant: Boolean,
    )

    private val lately = ArrayDeque<Done>()

    @Volatile private var view: ScreenView? = null

    @Volatile private var viewAt = 0L

    private var actedAt = 0L

    private var roundView: ScreenView? = null

    private var picture: Pixels? = null

    private val told = HashSet<String>()

    @Volatile private var concern: Pair<String, Concern>? = null

    fun concern(label: String): Concern? = concern?.takeIf { it.first == label }?.second

    private fun risk(
        step: List<String>,
        v: ScreenView?,
    ): String? = AskFirst.risk(step, v, task)?.also { label -> concern = Concern.of(label, v)?.let { label to it } }

    fun reset() {
        synchronized(lately) { lately.clear() }
        view = null
        picture = null
        told.clear()
        concern = null
    }

    suspend fun run(
        name: String,
        args: JSONObject,
    ): Outcome {
        val confirmed = args.optBoolean("confirmed")
        val steps =
            when (name) {
                "read_screen" -> emptyList()
                "tap" -> listOf(listOf("tap") + target(args.optString("target")))
                "type_text" -> typing(args)
                "scroll" -> listOf(listOf("scroll", args.optString("direction").lowercase()))
                "go" -> listOf(listOf(place(args.optString("place"))))
                "open_app" -> listOf(listOf("open", args.optString("name")))
                "wait_for" -> listOf(listOf("wait", args.optString("text"), args.optInt("seconds", WAIT_S).coerceIn(1, WAIT_MAX_S).toString()))
                "steps" -> args.optJSONArray("steps")?.let(::parsed) ?: return error("steps is a list of commands, such as [\"tap Search\", \"type \\\"pizza\\\"\", \"key enter\"]")
                "draw" -> return drawn(args.optJSONArray("marks"))
                "game" -> return Outcome(JSONObject().put("result", gameCommand(splitStep(args.optString("command")).orEmpty()).text.take(MAX_RESULT)))
                "screen" -> return screen(args.optString("command"), confirmed)
                else -> return error("no tool called $name")
            }
        return walk(steps.map(Spot::scaled), confirmed)
    }

    private suspend fun screen(
        command: String,
        confirmed: Boolean,
    ): Outcome {
        val words = splitStep(command)?.takeIf { it.isNotEmpty() } ?: return error("quotes don't close")
        if (words[0] == "do") return walk(words.drop(1).map { splitStep(it).orEmpty() }, confirmed)
        if (words[0] in QUIET) return Outcome(JSONObject().put("result", commands().run(words).text.take(MAX_RESULT)))
        return walk(listOf(words), confirmed)
    }

    private suspend fun walk(
        steps: List<List<String>>,
        confirmed: Boolean,
    ): Outcome {
        for ((i, asked) in steps.withIndex()) {
            var step = asked
            if (step.isEmpty()) return error("step ${i + 1} is empty or its quotes don't close")
            val where = if (steps.size > 1) "step ${i + 1} of ${steps.size} (${step.joinToString(" ")}): " else ""
            var v = look(step)
            step = nudged(step, v)
            var kept = keep(step, v)
            if (!already(step)) {
                val until = now() + if (i > 0) LATER_MS else 0
                val before = v
                var moved = false
                var quick: Boolean
                while (true) {
                    risk(step, v)?.let { risk ->
                        habits?.askedFirst()
                        ask(risk, confirmed)?.let { no -> return Outcome(seen(no.apply { if (i > 0) put("done_before_it", i) }), asks = risk.takeIf { no.has(NEEDS_YES) }, left = steps.drop(i)) }
                    }
                    quick = blind(step, v) && steps.getOrNull(i + 1)?.let { blind(it, v) } == true
                    val answer = commands().run(step, quick)
                    if (answer.text.startsWith("ok")) break
                    if (!moved && MOVED in answer.text) {
                        moved = true
                        v = read()
                        step = sameThing(step, before, v) ?: return seenOutcome(JSONObject().put("error", where + LOOK_FIRST))
                        continue
                    }
                    if (now() >= until || !mayCome(step, answer)) return seenOutcome(JSONObject().put("error", where + answer.text.substringAfter(": ").take(MAX_ERROR)))
                    sleep(REPLAY_STEP_MS)
                    v = read()
                    kept = keep(step, v)
                }
                remember(step, byInstant = false)
                acted(quick)
            }
            if (step[0] != "wait") habits?.did(kept)
        }
        return seenOutcome(JSONObject().put("result", "done"))
    }

    private fun mayCome(
        step: List<String>,
        answer: PhoneAnswer,
    ) = answer is PhoneAnswer.Error && step[0] in COMES && NOT_YET.any { it in answer.text }

    suspend fun step(
        words: List<String>,
        shown: ScreenView?,
        later: Boolean,
        yesTo: String? = null,
        label: String? = null,
    ): String? {
        val until = now() + if (later) LATER_MS else SOON_MS
        var first = true
        var moved = false
        while (true) {
            val v = if (first && (!later || blind(words, shown))) shown else read()
            first = false
            val step = nudged(if (later || moved) sameThing(words, shown, v) ?: return LOOK_FIRST else words, v)
            (risk(step, v) ?: named(label, v))?.let { risk ->
                habits?.askedFirst()
                if (risk != yesTo && !covers(risk)) return Spot.ASKS + risk
            }
            val kept = keep(step, v)
            val quick = blind(step, v)
            val answer = commands().run(step, quick)
            if (answer.text.startsWith("ok")) {
                acted(quick)
                if (step[0] != "wait") habits?.did(kept)
                return null
            }
            if (!moved && MOVED in answer.text) {
                moved = true
                continue
            }
            if (now() >= until || !mayCome(step, answer)) return answer.text.substringAfter(": ").take(MAX_ERROR)
            sleep(REPLAY_STEP_MS)
        }
    }

    private fun named(
        label: String?,
        v: ScreenView?,
    ): String? = label?.takeIf(AskFirst::risky)?.also { concern = Concern.of(it, v)?.let { about -> label to about } }

    fun unnamed(
        step: List<String>,
        v: ScreenView?,
    ): Boolean {
        if (step.size != 3 || step[0] != "tap" && step[0] != "hold" || !step.drop(1).all { AskFirst.POINT.matches(it) }) return false
        val x = AskFirst.place(step[1], v?.width ?: return true)
        val y = AskFirst.place(step[2], v.height)
        return v.nodes.none { it.click && it.said.isNotEmpty() && x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] }
    }

    suspend fun goOn(
        steps: List<List<String>>,
        did: MutableList<String> = ArrayList(),
    ): Played {
        val shown = view
        for ((i, words) in steps.withIndex()) {
            val said = Errand.shown(if (words[0] == "tap" && words.size == 2) listOf("tap", words[1].toIntOrNull()?.let(::labelOf) ?: words[1]) else words)
            step(words, shown, later = i > 0)?.let { why -> return Played(did, why.removePrefix(Spot.ASKS), why.startsWith(Spot.ASKS)) }
            remember(words, byInstant = true)
            did += said
        }
        return Played(did, null, asks = false)
    }

    private fun sameThing(
        words: List<String>,
        shown: ScreenView?,
        now: ScreenView?,
    ): List<String>? {
        val id = words.getOrNull(1)?.toIntOrNull()?.takeIf { (words[0] in setOf("tap", "hold") && words.size == 2) || (words[0] in setOf("fill", "set") && words.size == 3) } ?: return words
        val was = shown?.ids?.indexOf(id)?.takeIf { it >= 0 }?.let(shown.nodes::get) ?: return null
        val still = now?.ids?.indexOf(id)?.takeIf { it >= 0 }?.let(now.nodes::get)
        if (still != null && still.role == was.role && still.res == was.res && (still.edit || still.said == was.said)) return words
        val name = was.said.firstOrNull() ?: return null
        return if (words.size == 2) listOf(words[0], "text", name) else listOf(words[0], name, words[2])
    }

    suspend fun onScreen(): ScreenView? = (recent() ?: read())?.listed()

    suspend fun written(
        v: ScreenView,
        on: Pixels? = null,
    ): ScreenView {
        val c = control()?.takeIf { v.pictureOnly } ?: return v
        return c.written(v, on).also {
            if (it === v) return v
            view = it
            commands().saw(it)
        }
    }

    fun untouchedSince(at: Long): Boolean = (control()?.quietFor() ?: 0) > now() - at

    suspend fun comes(
        text: String,
        before: ScreenView?,
    ): Boolean {
        val want = text.trim()
        if (want.length < 2 || (before != null && says(before, want))) return false
        val until = now() + COMES_MS
        while (true) {
            if (read()?.let { says(it, want) || says(written(it), want) } == true) return true
            if (now() >= until) return false
            sleep(REPLAY_STEP_MS)
        }
    }

    suspend fun wentThrough(label: String): Boolean {
        val until = now() + THROUGH_MS
        while (true) {
            val v = read()
            if (v == null || Listing.bare(v)) {
                sleep(UNSEEN_MS)
                return true
            }
            if (v.nodes.none { n -> n.click && !n.disabled && n.said.any { it.contains(label, ignoreCase = true) } }) return true
            if (now() >= until) return false
            sleep(REPLAY_STEP_MS)
        }
    }

    private fun says(
        v: ScreenView,
        text: String,
    ): Boolean {
        val whole = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(text)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        return v.app.label.equals(text, ignoreCase = true) || v.nodes.any { n -> !n.edit && n.said.any { it.equals(text, ignoreCase = true) || (text.length >= SURE && whole.containsMatchIn(it)) } }
    }

    private fun nudged(
        step: List<String>,
        v: ScreenView?,
    ): List<String> {
        if (v == null || step.size != 3 || step[0] !in setOf("tap", "hold") || !step.drop(1).all { AskFirst.POINT.matches(it) } || Listing.bare(v)) return step
        val x = AskFirst.place(step[1], v.width)
        val y = AskFirst.place(step[2], v.height)
        val whole = v.width.toLong() * v.height
        val small = v.nodes.filter { size(it) < whole / 2 }
        if (small.any { x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] && (it.click || it.edit || it.checked != null || it.range != null || it.said.isNotEmpty()) }) return step

        fun off(n: ScreenNode) = hypot(maxOf(n.bounds[0] - x, x - n.bounds[2], 0).toFloat(), maxOf(n.bounds[1] - y, y - n.bounds[3], 0).toFloat())
        val near = small.filter { (it.click || it.edit || it.checked != null) && !it.disabled && off(it) <= minOf(v.width, v.height) * NEAR_MISS }.sortedWith(compareBy(::off, ::size))
        val b = near.firstOrNull()?.bounds ?: return step
        val other = near.firstOrNull { it.bounds[0] > b[0] || it.bounds[1] > b[1] || it.bounds[2] < b[2] || it.bounds[3] < b[3] }
        if (other != null && off(other) < off(near[0]) * CLEARLY) return step
        return listOf(step[0], Spot.percent((b[0] + b[2]) / 2f / v.width), Spot.percent((b[1] + b[3]) / 2f / v.height))
    }

    fun about(v: ScreenView?): List<String> = v?.app?.pkg?.let(notesOf).orEmpty()


    private fun acted(quick: Boolean = false) {
        if (quick) return
        actedAt = now()
        viewAt = 0
        picture = null
    }

    private fun blind(
        step: List<String>,
        v: ScreenView?,
    ) = v != null && Listing.bare(v) && step.size == 3 && step[0] == "tap" && step.drop(1).all { AskFirst.POINT.matches(it) }

    private suspend fun keep(
        step: List<String>,
        v: ScreenView?,
    ): RouteStep? {
        if (habits?.recording != true) return null
        val rest = step.drop(1)
        return when (step[0]) {
            "open", "back", "home", "recents", "notifications", "quick", "enter", "key" -> RouteStep(step)
            "scroll" -> RouteStep(step).takeIf { rest.size == 1 || rest.firstOrNull() == "to" }
            "type", "fill" -> if (rest.size == 1) RouteStep(step) else v?.let { at(rest.take(1), it)?.let { i -> named(it, i) } }?.let { RouteStep(listOf(step[0], it, rest[1])) }
            "tap", "hold" -> v?.let { pressed(step[0], rest, it) }
            else -> null
        }
    }

    private suspend fun pressed(
        word: String,
        rest: List<String>,
        v: ScreenView,
    ): RouteStep? {
        val i = at(rest, v)
        if (i != null) named(v, i)?.let { return RouteStep(listOf(word, "text", it), was = v.switchAt(i)) }
        val (x, y) =
            when {
                i != null -> v.nodes[i].bounds.let { (it[0] + it[2]) / 2f / v.width to (it[1] + it[3]) / 2f / v.height }
                rest.size == 2 && rest.all { AskFirst.POINT.matches(it) } -> {
                    val (w, h) = control()?.size() ?: (v.width to v.height)
                    AskFirst.place(rest[0], w).toFloat() / w to AskFirst.place(rest[1], h).toFloat() / h
                }
                else -> return null
            }
        val p = picture ?: frame(actedAt) ?: control()?.look(SIGHT_EDGE) ?: return null
        picture = p
        return Sight.look(p, x, y)?.let { RouteStep(listOf(word, Spot.percent(x), Spot.percent(y)), sight = it) }
    }

    private fun at(
        rest: List<String>,
        v: ScreenView,
    ): Int? {
        if (rest.size == 2 && rest.all { AskFirst.POINT.matches(it) }) {
            val (w, h) = control()?.size() ?: (v.width to v.height)
            val x = AskFirst.place(rest[0], w)
            val y = AskFirst.place(rest[1], h)
            return v.nodes.withIndex().filter { (_, n) -> (n.click || n.edit) && x in n.bounds[0]..n.bounds[2] && y in n.bounds[1]..n.bounds[3] }.minByOrNull { size(it.value) }?.index
        }
        rest.singleOrNull()?.toIntOrNull()?.let { id -> return v.ids.indexOf(id).takeIf { it >= 0 } }
        return only(v, if (rest.size == 2 && rest[0] == "text") rest[1] else rest.joinToString(" "))
    }

    private fun only(
        v: ScreenView,
        label: String,
    ): Int? {
        val nodes = v.nodes.withIndex().filter { !it.value.disabled }
        val hits = nodes.filter { (_, n) -> n.said.any { it.equals(label, true) } }.ifEmpty { nodes.filter { (_, n) -> n.said.any { it.contains(label, true) } } }
        return hits.filter { it.value.click || it.value.edit }.ifEmpty { hits }.singleOrNull()?.index
    }

    private fun named(
        v: ScreenView,
        i: Int,
    ): String? = v.nodes[i].let { n -> if (n.edit) n.label.ifEmpty { n.desc }.ifEmpty { n.text } else n.said.firstOrNull() }?.takeIf { it.isNotEmpty() && only(v, it) == i }

    suspend fun replay(
        steps: List<RouteStep>,
        did: MutableList<String> = ArrayList(),
        patient: Boolean = false,
    ): Played {
        val times = if (patient) PATIENT else 1
        for ((i, s) in steps.withIndex()) {
            val opened = steps.getOrNull(i - 1)?.takeIf { it.words[0] == "open" }
            val why =
                when (val first = again(s, times * if (opened != null) REPLAY_FIRST_MS else REPLAY_WAIT_MS, loading = opened.takeIf { patient })) {
                    NOT_THERE -> if (opened == null) first else fromItsStart(opened, s)
                    else -> first
                }
            if (why != null) return Played(did, why.removePrefix(Spot.ASKS), why.startsWith(Spot.ASKS))
            did += s.words.filterIndexed { n, w -> n == 0 || w != "text" }.joinToString(" ")
        }
        return Played(did, null, asks = false)
    }

    private suspend fun fromItsStart(
        opened: RouteStep,
        next: RouteStep,
    ): String? {
        val app = control()?.front()?.pkg
        commands().run(listOf("back"))
        acted()
        if (control()?.front()?.pkg != app) again(opened, REPLAY_WAIT_MS)?.let { return it }
        return again(next, REPLAY_WAIT_MS)
    }

    private suspend fun again(
        s: RouteStep,
        patience: Long,
        loading: RouteStep? = null,
    ): String? {
        val from = now()
        while (true) {
            var v = read()
            var step: List<String>? = s.words
            if (s.sight != null) {
                val spot = Spot.place(s.words.drop(1).joinToString(" ")) ?: return NOT_THERE
                step = control()?.look(SIGHT_EDGE)?.let { Sight.find(it, s.sight, spot.first, spot.second) }?.let { listOf(s.words[0], Spot.percent(it.x), Spot.percent(it.y)) }
            } else if (s.words.size == 3) {
                val name = if (s.words[1] == "text") s.words[2] else s.words[1]
                if (v != null && s.words[0] != "scroll" && only(v, name) == null) v = written(v)
                val i = v?.let { only(it, name) }
                if (i != null && s.was != null && v.switchAt(i)?.let { it != s.was } == true) return null
                if (i == null && s.words[0] != "scroll") step = null
            }
            var why = NOT_THERE
            if (step != null) {
                AskFirst.risk(step, v, task)?.takeUnless(covers)?.let { return Spot.ASKS + it }
                val answer = commands().run(step)
                acted()
                if (answer.text.startsWith("ok")) return null
                why = answer.text.substringAfter(": ").take(MAX_ERROR)
                if (answer !is PhoneAnswer.Error) return why
            }
            val stillLoads = loading != null && (v == null || v.pictureOnly || !loading.opened(v.app))
            if (now() >= from + if (stillLoads) maxOf(LOADS_MS, patience) else patience) return why
            sleep(REPLAY_STEP_MS)
        }
    }

    private fun RouteStep.opened(front: ScreenApp): Boolean = words.last().let { it.equals(front.label, ignoreCase = true) || it == front.pkg || ':' in it }

    suspend fun listing(): ScreenView? {
        val age = now() - viewAt
        return view?.takeIf { age < LISTED_MS && (control()?.quietFor() ?: 0) > age } ?: read()
    }

    fun recent(): ScreenView? {
        val age = now() - viewAt
        return view?.takeIf { age < JUST_READ_MS && (control()?.quietFor() ?: 0) > age }
    }

    suspend fun told(message: String): Outcome = seenOutcome(JSONObject().put("result", message))

    suspend fun warm() {
        settled() ?: read()
    }

    private fun settled(): ScreenView? {
        val age = now() - viewAt
        return view?.takeIf { age < FRESH_MS || (age < WARM_MS && (control()?.quietFor() ?: 0) > age) }
    }

    suspend fun follow(
        word: String,
        x: Float,
        y: Float,
    ): RouteStep? {
        val c = control() ?: return null
        val listed = listing() ?: return null
        val v = if (listed.pictureOnly) written(listed) else listed
        val spot = listOf(Spot.percent(x), Spot.percent(y))
        val step = pressed(word, spot, v)
        val i = at(spot, v)?.takeIf { step != null && step.sight == null && !v.nodes[it].edit }
        val px = (x * v.width).toInt()
        val py = (y * v.height).toInt()
        val hold = word == "hold"
        val did = if (i != null) (if (hold) c.hold(v.ids[i]) else c.tap(v.ids[i])) else if (hold) c.hold(px, py) else c.tap(px, py)
        acted()
        return step.takeIf { did }
    }

    suspend fun followed(
        from: Pair<Float, Float>,
        to: Pair<Float, Float>,
        ms: Long,
    ): RouteStep? {
        val c = control() ?: return null
        val v = listing() ?: return null

        fun at(p: Pair<Float, Float>) = (p.first * v.width).toInt() to (p.second * v.height).toInt()
        val (x, y) = at(from)
        val slides = v.nodes.any { it.range != null && x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] }
        val dx = to.first - from.first
        val dy = to.second - from.second
        val step =
            when {
                v.pictureOnly || slides -> listOf("swipe", Spot.percent(from.first), Spot.percent(from.second), Spot.percent(to.first), Spot.percent(to.second))
                abs(dy) * v.height >= abs(dx) * v.width -> listOf("scroll", if (dy < 0) "down" else "up")
                else -> listOf("scroll", if (dx < 0) "right" else "left")
            }
        val did = c.swipe(from.let(::at), to.let(::at), ms.coerceIn(SWIFTEST_MS, SLOWEST_MS))
        acted()
        return RouteStep(step).takeIf { did || step[0] == "scroll" }
    }

    suspend fun undo(): Pair<Boolean, String> {
        val answer = commands().run(listOf("undo"))
        acted()
        val ok = answer is PhoneAnswer.Ok
        return ok to if (ok) JSONObject(answer.text.substringAfter('\n')).optString("did") else answer.text.substringAfter(": ").take(MAX_ERROR)
    }

    suspend fun scrolls(way: String): Boolean = commands().run(listOf("scroll", way)).text.startsWith("ok").also { acted() }

    suspend fun again(words: List<String>): String? {
        val v = read()
        val flick = FLICKS[words.getOrNull(1)]?.takeIf { words[0] == "scroll" && words.size == 2 } ?: return step(words, v, later = false)
        val stuck = v != null && !Listing.bare(v) && Listing.stays(roundView, v)
        roundView = v
        if (!stuck) {
            val why = step(words, v, later = false)
            if (why == null || why.startsWith(Spot.ASKS)) return why
        }
        step(flick, v, later = false)?.let { return it }
        sleep(FLICKED_MS)
        return STILL.takeIf { v != null && !Listing.bare(v) && Listing.stays(v, read()) }
    }

    suspend fun words(): Int? = Listing.words(read())

    suspend fun stillShows(before: ScreenView?): Boolean = Listing.sharesMost(before, read())

    suspend fun says(text: String): Boolean = read()?.let { says(it, text) || says(written(it), text) } == true

    suspend fun instant(
        command: Instant,
        apps: () -> List<String>,
    ): String? {
        when (command) {
            is Instant.Search -> return search(command.text)
            is Instant.Type -> return typed(command.text)
            is Instant.ToTheEnd -> return toTheEnd(command.way)
            else -> Unit
        }
        val step = stepOf(command, apps) ?: return null
        val named = labelled(command, step)
        val times = (command as? Instant.Go)?.times ?: (command as? Instant.Scroll)?.times ?: 1
        if (take(named, byInstant = false)) return null
        remember(named, byInstant = true)
        for (n in 1..times) {
            if (commands().run(step, n < times).text.startsWith("ok")) continue
            take(named, byInstant = true)
            return if (n == 1) null else named.joinToString(" ") + " $n times".takeIf { n > 1 }.orEmpty()
        }
        acted()
        return named.joinToString(" ") + if (times > 1) " $times times" else ""
    }

    private fun labelled(
        command: Instant,
        step: List<String>,
    ): List<String> =
        when (command) {
            is Instant.Tap -> listOf("tap", command.label)
            is Instant.Nth, is Instant.Number -> listOf("tap", step[1].toIntOrNull()?.let(::labelOf) ?: step[1])
            else -> step
        }

    private suspend fun stepOf(
        command: Instant,
        apps: () -> List<String>,
    ): List<String>? =
        when (command) {
            is Instant.Go -> listOf(command.place).takeUnless { command.place == "home" && control()?.front()?.pkg.orEmpty().contains(NAVIGATES) }
            is Instant.Scroll -> listOf("scroll", command.way)
            is Instant.Open -> Instant.app(command.name, apps())?.let { listOf("open", it) }
            is Instant.Tap -> pressable { Instant.target(command.label, it) }
            is Instant.Nth -> pressable { Instant.pick(command.at, it) }
            is Instant.Number -> pressable { v -> command.id.takeIf { it in v.ids && it in numbered } }
            Instant.Enter -> listOf("key", "enter").takeIf { AskFirst.risk(listOf("key", "enter"), settled() ?: read(), task)?.let(covers) != false }
            else -> null
        }

    private suspend fun pressable(find: (ScreenView) -> Int?): List<String>? {
        val listed = settled() ?: read() ?: return null
        val v = if (find(listed) == null) written(listed) else listed
        val id = find(v) ?: return null
        val step = listOf("tap", id.toString())
        return step.takeIf { AskFirst.risk(it, v, task)?.let(covers) != false }
    }

    private suspend fun typed(text: String): String? {
        val v = settled() ?: read() ?: return null
        val focused = v.nodes.any { it.edit && it.focused }
        val only = v.nodes.withIndex().singleOrNull { (_, n) -> n.edit && !n.disabled }?.let { v.ids[it.index] }
        val step = if (focused) listOf("type", text) else listOf("type", (only ?: return null).toString(), text)
        remember(listOf("type", text), byInstant = true)
        if (!commands().run(step).text.startsWith("ok")) {
            take(listOf("type", text), byInstant = true)
            return null
        }
        acted()
        return "type $text"
    }

    private suspend fun search(text: String): String? {
        val v = settled() ?: read() ?: return null
        if (searchField(v) == null) {
            val button =
                v.nodes.withIndex().filter { (_, n) -> n.click && !n.disabled && (n.said + n.res.replace('_', ' ')).any { SEARCHES.containsMatchIn(it) && it.length <= SEARCH_LABEL } }
                    .minByOrNull { size(it.value) } ?: return null
            if (!commands().run(listOf("tap", v.ids[button.index].toString()), true).text.startsWith("ok")) return null
            acted()
        }
        val until = now() + REPLAY_WAIT_MS
        while (true) {
            val here = read()
            val field = here?.let(::searchField)
            if (field != null) {
                if (!commands().run(listOf("fill", field.toString(), text), true).text.startsWith("ok")) return null
                val sent = AskFirst.risk(listOf("key", "enter"), read(), task) == null && commands().run(listOf("key", "enter")).text.startsWith("ok")
                acted()
                return if (sent) "search for $text" else "type $text in the search box"
            }
            if (now() >= until) return null
            sleep(REPLAY_STEP_MS)
        }
    }

    private fun searchField(v: ScreenView): Int? {
        val fields = v.nodes.withIndex().filter { it.value.edit && !it.value.disabled }
        fun looks(n: ScreenNode) = (n.said + n.res.replace('_', ' ')).any(SEARCHES::containsMatchIn)
        return (fields.firstOrNull { it.value.focused && looks(it.value) } ?: fields.singleOrNull { looks(it.value) } ?: fields.singleOrNull()?.takeIf { it.value.focused && !COMPOSES.containsMatchIn((it.value.said + it.value.res).joinToString(" ")) })?.let { v.ids[it.index] }
    }

    private suspend fun toTheEnd(way: String): String? {
        var last = read()?.nodes?.map { it.said to it.bounds }
        for (n in 1..MOST_SCROLLS) {
            if (!commands().run(listOf("scroll", way), true).text.startsWith("ok")) return if (n == 1) null else "scroll to the ${if (way == "up") "top" else "bottom"}"
            sleep(SCROLLED_MS)
            val now = read()?.nodes?.map { it.said to it.bounds }
            if (now == null || now == last) break
            last = now
        }
        acted()
        return "scroll to the ${if (way == "up") "top" else "bottom"}"
    }

    suspend fun several(
        all: List<Instant>,
        apps: () -> List<String>,
        did: MutableList<String> = ArrayList(),
    ): Played {
        for (one in all) {
            val until = now() + REPLAY_WAIT_MS
            while (true) {
                val v = read()
                if (one is Instant.Tap && v != null) Instant.target(one.label, v)?.let { id -> AskFirst.risk(listOf("tap", id.toString()), v, task)?.takeUnless(covers)?.let { return Played(did, it, asks = true) } }
                if (one == Instant.Enter) AskFirst.risk(listOf("key", "enter"), v, task)?.takeUnless(covers)?.let { return Played(did, it, asks = true) }
                val done = instant(one, apps)
                if (done != null) {
                    did += done
                    break
                }
                if (one is Instant.Open || now() >= until) return Played(did, NOT_THERE, asks = false)
                sleep(REPLAY_STEP_MS)
            }
        }
        return Played(did, null, asks = false)
    }

    @Volatile private var numbered = emptySet<Int>()

    suspend fun numbers(on: Boolean): List<Mark>? {
        if (!on) {
            numbered = emptySet()
            return emptyList()
        }
        val v = listing() ?: return null
        val shown = v.nodes.withIndex().filter { (_, n) -> (n.click || n.edit || n.checked != null) && !n.disabled }
        numbered = shown.map { v.ids[it.index] }.toSet()
        return shown.map { (at, n) -> Mark(Mark.Shape.Number, n.bounds, label = v.ids[at].toString()) }
    }

    private suspend fun already(step: List<String>): Boolean {
        val named = if (step[0] == "tap" && step.size == 2) step[1].toIntOrNull()?.let { id -> labelOf(id)?.let { listOf("tap", it) } } ?: step else step
        return take(named, byInstant = true)
    }

    private fun remember(
        step: List<String>,
        byInstant: Boolean,
    ) = synchronized(lately) {
        lately += Done(if (step[0] == "tap" && step.size == 2) listOf("tap", step[1].toIntOrNull()?.let(::labelOf) ?: step[1]) else step, now(), byInstant)
        while (lately.size > MAX_LATELY) lately.removeFirst()
    }

    private fun take(
        step: List<String>,
        byInstant: Boolean,
    ): Boolean =
        synchronized(lately) {
            lately.removeAll { now() - it.at > SAME_MS }
            val at = lately.indexOfFirst { it.byInstant == byInstant && matches(it.step, step) }
            if (at >= 0) lately.removeAt(at)
            at >= 0
        }

    private fun matches(
        a: List<String>,
        b: List<String>,
    ): Boolean = a.size == b.size && a.indices.all { Instant.same(a[it], b[it]) }

    private fun labelOf(id: Int): String? = view?.let { v -> v.ids.indexOf(id).takeIf { it >= 0 }?.let(v.nodes::get)?.said?.firstOrNull() }

    private suspend fun look(step: List<String>): ScreenView? =
        when (step[0]) {
            "tap", "hold" -> view?.takeIf { v -> step.getOrNull(1)?.toIntOrNull()?.let { it in v.ids } == true && step.size == 2 } ?: fresh()
            "enter", "key", "do" -> fresh()
            else -> view
        }

    private suspend fun fresh(): ScreenView? = view?.takeIf { now() - viewAt < FRESH_MS } ?: read()

    private suspend fun read(): ScreenView? =
        control()?.takeUnless { it.locked() }?.read()?.also {
            view = it
            viewAt = now()
            commands().saw(it)
        }

    private suspend fun seen(json: JSONObject): JSONObject {
        val v = read() ?: return json.put("screen", control()?.hidden()?.let { "This window keeps its contents to itself, like Android's own permission dialogs; only the user can answer it." } ?: "Nothing to read; look at the video.")
        json.put("screen", if (Listing.bare(v)) "${v.app.label} shows only a picture. Leave it to do_it: the fast hands see it sharper than you do. For a single press, tap takes the words on it." else v.brief(MAX_SCREEN))
        if (told.add(v.app.pkg)) {
            val known = listOfNotNull(aboutApp(v.app.pkg)) + notesOf(v.app.pkg)
            if (known.isNotEmpty()) json.put("notes_for_this_app", known.joinToString("; "))
        }
        return json
    }

    private suspend fun seenOutcome(json: JSONObject) = Outcome(seen(json), picture = Listing.bare(view))

    suspend fun stopped(why: String): JSONObject = seen(JSONObject().put("stopped", why))

    private suspend fun drawn(marks: JSONArray?): Outcome {
        val v = read()
        val (w, h) = control()?.size() ?: v?.let { it.width to it.height } ?: return error("screen access is off")
        val out = ArrayList<Mark>()
        for (i in 0 until (marks?.length() ?: 0)) {
            val m = marks?.optJSONObject(i) ?: continue
            val target = m.optString("target")
            val area = area(target, v, w, h) ?: return error("nothing on the screen matches \"$target\"")
            val to = m.optString("to").takeIf { it.isNotBlank() }?.let { area(it, v, w, h) ?: return error("nothing on the screen matches \"$it\"") }
            out += Mark(Mark.shape(m.optString("shape")), area, to, m.optString("label").takeIf { it.isNotBlank() })
        }
        draw(out)
        return Outcome(JSONObject().put("result", if (out.isEmpty()) "cleared the drawings" else "drew ${out.size}; the user sees it now"))
    }

    private fun area(
        target: String,
        view: ScreenView?,
        width: Int,
        height: Int,
    ): List<Int>? {
        val parts = target.trim().split(Regex("\\s+"))
        if (parts.size == 2 && parts.all { AskFirst.POINT.matches(it) }) {
            val (sx, sy) = Spot.scaled(listOf("tap") + parts).drop(1)
            val x = AskFirst.place(sx, width)
            val y = AskFirst.place(sy, height)
            val r = width / DOT_PART
            return listOf(x - r, y - r, x + r, y + r)
        }
        val nodes = view?.nodes.orEmpty()
        val name = target.trim()
        name.toIntOrNull()?.let { id -> return view?.ids?.indexOf(id)?.takeIf { it >= 0 }?.let { nodes[it].bounds } }
        if (name.isEmpty()) return null
        val hits = nodes.filter { n -> n.said.any { it.equals(name, true) } }.ifEmpty { nodes.filter { n -> n.said.any { it.contains(name, true) } } }
        return hits.minByOrNull(::size)?.bounds
    }

    private fun size(n: ScreenNode) = (n.bounds[2] - n.bounds[0]).toLong() * (n.bounds[3] - n.bounds[1])

    private fun typing(args: JSONObject): List<List<String>> {
        val into = args.optString("target").trim()
        val at = if (into.isEmpty()) emptyList() else target(into)
        val word = if (args.optBoolean("replace")) "fill" else "type"
        val type = if (at.size == 2) listOf(listOf("tap") + at, listOf(word, args.optString("text"))) else listOf(listOf(word) + at + args.optString("text"))
        return type + if (args.optBoolean("enter")) listOf(listOf("key", "enter")) else emptyList()
    }

    private fun parsed(steps: JSONArray): List<List<String>> = (0 until steps.length().coerceAtMost(MAX_STEPS)).map { splitStep(steps.optString(it)).orEmpty() }.flatMap { if (it.firstOrNull() == "do") it.drop(1).map { inner -> splitStep(inner).orEmpty() } else listOf(it) }

    private fun target(target: String): List<String> {
        val parts = target.trim().split(Regex("\\s+"))
        return if (parts.size == 2 && parts.all { AskFirst.POINT.matches(it) }) parts else listOf(target.trim())
    }

    private fun place(word: String): String = word.trim().lowercase().let { if (it == "recent" || it == "recent apps") "recents" else it }

    private fun error(why: String) = Outcome(JSONObject().put("error", why))

    companion object {
        const val LOOK_FIRST = "it has to look again first"
        const val NEEDS_YES = "needs_confirmation"
        const val STILL = "nothing moves there any more"
        private val FLICKS =
            mapOf(
                "down" to listOf("swipe", "50%", "72%", "50%", "28%"),
                "up" to listOf("swipe", "50%", "28%", "50%", "72%"),
                "right" to listOf("swipe", "85%", "50%", "15%", "50%"),
                "left" to listOf("swipe", "15%", "50%", "85%", "50%"),
            )
        private const val FLICKED_MS = 500L
        private const val MOVED = "changed while the user was asked"
        private const val LATER_MS = 3_000L
        private const val SOON_MS = 700L
        private val COMES = setOf("tap", "hold", "type", "fill", "set", "key", "enter", "scroll")
        private val NOT_YET = listOf("nothing on the screen says", "nothing can say", "no text field has the focus", "nothing on the screen scrolls", "nothing on the screen to read", "no such node")
        private val QUIET = setOf("note", "notes", "unnote", "tasks", "save", "forget", "dump")
        private const val NAVIGATES = "maps"
        private const val MAX_RESULT = 6_000
        private const val MAX_SCREEN = 3_000
        private const val MAX_ERROR = 600
        private const val MAX_STEPS = 12
        private const val MAX_LATELY = 12
        private const val SAME_MS = 6_000L
        private const val FRESH_MS = 1_200L
        private const val WAIT_S = 5
        private const val WAIT_MAX_S = 20
        private const val DOT_PART = 18
        private const val NOT_THERE = "the next button isn't on the screen"
        private const val SIGHT_EDGE = 640
        private const val COMES_MS = 2_500L
        private const val THROUGH_MS = 8_000L
        private const val UNSEEN_MS = 3_000L
        private const val SURE = 4
        private const val NEAR_MISS = 0.05f
        private const val CLEARLY = 1.6f
        private const val PATIENT = 2
        private const val SWIFTEST_MS = 60L
        private const val SLOWEST_MS = 1_000L
        private const val REPLAY_FIRST_MS = 2_000L
        private const val LOADS_MS = 15_000L
        private const val REPLAY_WAIT_MS = 4_000L
        private const val REPLAY_STEP_MS = 120L
        private const val LISTED_MS = 1_000L
        private const val JUST_READ_MS = 700L
        private const val WARM_MS = 8_000L
        private const val MOST_SCROLLS = 40
        private const val SCROLLED_MS = 250L
        private const val SEARCH_LABEL = 40
        private val SEARCHES = Regex("\\b(search|find|where to|look up)", RegexOption.IGNORE_CASE)
        private val COMPOSES = Regex("message|chat|reply|comment|compose|post|note", RegexOption.IGNORE_CASE)
    }
}
