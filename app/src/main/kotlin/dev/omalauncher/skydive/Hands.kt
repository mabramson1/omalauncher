package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenCommands
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.gameCommand
import dev.omalauncher.linux.splitStep
import org.json.JSONArray
import org.json.JSONObject

internal class Hands(
    private val commands: () -> ScreenCommands,
    private val control: () -> ScreenControl?,
    private val ask: suspend (String, Boolean) -> JSONObject?,
    private val notesOf: (String) -> List<String> = { emptyList() },
    private val aboutApp: (String) -> String? = { null },
    private val task: (String) -> List<List<String>>? = { null },
    private val draw: suspend (List<Mark>) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    class Outcome(
        val json: JSONObject,
        val picture: Boolean = false,
    )

    private class Done(
        val step: List<String>,
        val at: Long,
        val byInstant: Boolean,
    )

    private val lately = ArrayDeque<Done>()

    private var view: ScreenView? = null

    private var viewAt = 0L

    private val told = HashSet<String>()

    fun reset() {
        synchronized(lately) { lately.clear() }
        view = null
        told.clear()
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
        return walk(steps, confirmed)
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
        for ((i, step) in steps.withIndex()) {
            if (step.isEmpty()) return error("step ${i + 1} is empty or its quotes don't close")
            val where = if (steps.size > 1) "step ${i + 1} of ${steps.size} (${step.joinToString(" ")}): " else ""
            if (!already(step)) {
                AskFirst.risk(step, look(step), task)?.let { risk ->
                    ask(risk, confirmed)?.let { no -> return Outcome(seen(no.apply { if (i > 0) put("done_before_it", i) })) }
                }
                val answer = commands().run(step).text
                if (!answer.startsWith("ok")) return seenOutcome(JSONObject().put("error", where + answer.substringAfter(": ").take(MAX_ERROR)))
                remember(step, byInstant = false)
            }
        }
        return seenOutcome(JSONObject().put("result", "done"))
    }

    suspend fun instant(
        command: Instant,
        apps: () -> List<String>,
    ): String? {
        val step =
            when (command) {
                Instant.Stop -> return null
                is Instant.Go -> listOf(command.place).takeUnless { command.place == "home" && control()?.front()?.pkg.orEmpty().contains(NAVIGATES) }
                is Instant.Scroll -> listOf("scroll", command.way)
                is Instant.Open -> Instant.app(command.name, apps())?.let { listOf("open", it) }
                is Instant.Tap -> {
                    val now = fresh() ?: return null
                    val id = Instant.target(command.label, now) ?: return null
                    if (now.nodes[now.ids.indexOf(id)].let(AskFirst::risky)) return null
                    listOf("tap", id.toString())
                }
            } ?: return null
        val named = if (command is Instant.Tap) listOf("tap", command.label) else step
        if (take(named, byInstant = false)) return null
        remember(named, byInstant = true)
        if (!commands().run(step).text.startsWith("ok")) {
            take(named, byInstant = true)
            return null
        }
        return named.joinToString(" ")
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
        json.put("screen", if (v.nodes.isEmpty()) "${v.app.label} lists nothing, like a game or a picture: use the video, and tap places like \"50% 85%\"." else v.brief(MAX_SCREEN))
        if (told.add(v.app.pkg)) {
            val known = listOfNotNull(aboutApp(v.app.pkg)) + notesOf(v.app.pkg)
            if (known.isNotEmpty()) json.put("notes_for_this_app", known.joinToString("; "))
        }
        return json
    }

    private suspend fun seenOutcome(json: JSONObject) = Outcome(seen(json), picture = view?.nodes?.isEmpty() != false)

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
            val x = AskFirst.place(parts[0], width)
            val y = AskFirst.place(parts[1], height)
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

    private companion object {
        val QUIET = setOf("note", "notes", "unnote", "tasks", "save", "forget", "dump")
        const val NAVIGATES = "maps"
        const val MAX_RESULT = 6_000
        const val MAX_SCREEN = 5_000
        const val MAX_ERROR = 600
        const val MAX_STEPS = 12
        const val MAX_LATELY = 12
        const val SAME_MS = 6_000L
        const val FRESH_MS = 1_200L
        const val WAIT_S = 5
        const val WAIT_MAX_S = 20
        const val DOT_PART = 18
    }
}
