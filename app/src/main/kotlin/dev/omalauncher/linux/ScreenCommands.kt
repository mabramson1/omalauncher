package dev.omalauncher.linux

import dev.omalauncher.skydive.AskFirst
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

class ScreenCommands(
    private val declared: Boolean,
    private val control: () -> ScreenControl?,
    private val consent: ScreenConsent,
    private val save: (path: String, png: ByteArray) -> String?,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val tasks: ScreenTasks? = null,
    private val waitForUser: () -> Boolean = { false },
    private val waiting: (ScreenApp?) -> Unit = {},
    private val used: () -> Unit = {},
    private val notes: ScreenNotes? = null,
    private val useNotes: () -> Boolean = { true },
    private val doing: (ScreenStep) -> Unit = {},
    private val useGame: () -> Boolean = { true },
    private val useUndo: () -> Boolean = { true },
    private val held: () -> Boolean = { false },
    private val swift: Boolean = false,
    private val patient: Boolean = false,
) {
    private val games = java.util.Collections.synchronizedSet(HashSet<String>())

    private var working: ScreenApp? = null

    private var doneAt = 0L

    private val oneAtATime = Mutex()

    private class Did(
        val step: List<String>,
        val node: ScreenNode?,
        val was: Boolean?,
    ) {
        val label: String? get() = node?.said?.firstOrNull()
    }

    private val recorded = ArrayList<Did>()

    private var aim: Pair<ScreenNode, Boolean?>? = null

    private fun aimAt(
        view: ScreenView,
        at: Int,
    ) {
        aim = view.nodes[at] to view.switchAt(at)
    }

    private var replaying = false

    private var deadline = 0L

    @Volatile private var stoppedAt = Long.MIN_VALUE

    private var began = 0L

    private val stopped get() = stoppedAt >= began

    private val late get() = now() > deadline || stopped

    fun goOn() {
        stoppedAt = Long.MIN_VALUE
    }

    fun stop(forMs: Long = 0) {
        stoppedAt = now() + forMs
    }

    @Volatile private var seen: ScreenView? = null

    fun saw(view: ScreenView) {
        seen = view
    }

    private var hasty = false

    private suspend fun calm(c: ScreenControl) =
        when {
            hasty -> sleep(HASTY_MS)
            swift -> c.settleSoon()
            else -> c.settle()
        }

    private val shots = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    fun tookShot(guestPath: String): Boolean = guestPath in shots || SHOT_FILE.matches(guestPath)

    internal suspend fun run(
        args: List<String>,
        quick: Boolean = false,
    ): PhoneAnswer {
        val arrived = now()
        return oneAtATime.withLock {
            hasty = quick
            deadline = arrived + BUDGET_MS
            began = arrived
            when {
                stopped -> PhoneAnswer.Error(STOPPED)
                late -> PhoneAnswer.Error(LATE)
                else -> runAlone(args).let { if (stopped && !it.text.startsWith("ok")) PhoneAnswer.Error(STOPPED) else it }
            }
        }
    }

    private suspend fun runAlone(args: List<String>): PhoneAnswer {
        if (stopped) return PhoneAnswer.Error(STOPPED)
        val word = args.firstOrNull()?.takeIf { it.isNotEmpty() } ?: "dump"
        if (word !in WORDS) return PhoneAnswer.Usage("screen: one of ${WORDS.joinToString(", ")}")
        if (!declared) return PhoneAnswer.Error(NOT_HERE)
        val rest0 = args.drop(1)
        when (word) {
            "tasks" -> return if (rest0.isNotEmpty()) PhoneAnswer.Usage("screen tasks: no arguments") else listTasks()
            "save" -> return saveTask(rest0)
            "forget" -> return forgetTask(rest0)
        }
        val c = control() ?: return PhoneAnswer.Denied(OFF)
        if (c.locked()) return PhoneAnswer.Error(LOCKED)
        used()
        if (waitForUser()) awayFor(c)?.let { return it }
        while (held()) {
            if (late) return PhoneAnswer.Error(HELD)
            sleep(WAIT_STEP_MS)
        }
        c.aside()
        return command(c, word, args.drop(1)).also {
            working = c.front() ?: working
            doneAt = now()
            used()
        }
    }

    private suspend fun awayFor(c: ScreenControl): PhoneAnswer? {
        val left = working?.takeIf { now() - doneAt < SAME_TASK_MS } ?: return null
        val front = c.front() ?: return null
        if (front.pkg == left.pkg) return null
        if (now() - doneAt - c.frontChangedAgo() < CAUSED_MS) {
            working = front
            return null
        }
        waiting(left)
        try {
            while (true) {
                if (late) return PhoneAnswer.Error("the user went from ${left.label} to ${c.front()?.label ?: front.label} and hasn't come back; tell them you're waiting for ${left.label}, or ask what to do")
                sleep(WAIT_STEP_MS)
                if (c.front()?.pkg == left.pkg) {
                    c.settle()
                    doneAt = now()
                    return null
                }
            }
        } finally {
            waiting(null)
        }
    }

    private suspend fun command(
        c: ScreenControl,
        word: String,
        rest: List<String>,
    ): PhoneAnswer {
        if (word == "run") return runTask(c, rest)
        if (word == "do") return batch(c, rest)
        if (word == "note" || word == "notes" || word == "unnote") return note(c, word, rest)
        if (word == "undo") return undo(c, rest)
        aim = null
        val replay = if (word in ACTS && !replaying) replayable(c, word, rest) else null
        if (word in ACTS) doing(ScreenStep(word, stepTarget(word, replay?.drop(1) ?: rest)))
        return when (word) {
            "dump" -> if (rest.isNotEmpty()) PhoneAnswer.Usage("screen dump: no arguments") else dump(c)
            "shot" -> shot(c, rest)
            "open" -> open(c, rest)
            "tap" -> press(c, rest, "tap", { c.tap(it) }) { x, y -> c.tap(x, y) }
            "hold" -> press(c, rest, "hold", { c.hold(it) }) { x, y -> c.hold(x, y) }
            "scroll" -> scroll(c, rest)
            "swipe" -> swipe(c, rest)
            "drag" -> drag(c, rest)
            "type" -> text(c, rest, "type") { c.type(it) }
            "fill" -> text(c, rest, "fill") { c.fill(it) }
            "key" -> key(c, rest)
            "enter" -> key(c, listOf("enter") + rest)
            "wait" -> wait(c, rest)
            "zoom" -> zoom(c, rest)
            "set" -> set(c, rest)
            else -> global(rest) { c.go(ScreenPlace.entries.first { it.word == word }) }
        }.also {
            if (word in ACTS && it is PhoneAnswer.Ok) {
                calm(c)
                replay?.let(::record)
            }
        }
    }

    private fun stepTarget(
        word: String,
        rest: List<String>,
    ): String? =
        when (word) {
            "open" -> rest.firstOrNull()
            "tap", "hold" -> if (rest.size == 2 && rest[0] == "text") rest[1] else rest.singleOrNull()?.takeIf { it.whole() == null && it.percent() == null }
            "type", "fill" -> rest.lastOrNull()?.take(STEP_TEXT)
            else -> null
        }

    private suspend fun undo(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        if (!useUndo()) return PhoneAnswer.Error("undo is off in the launcher's voice settings")
        if (rest.isNotEmpty()) return PhoneAnswer.Usage("screen undo: no arguments; it reverses the last thing done on the screen")
        val view = c.read()
        val offered = view?.nodes?.indexOfFirst { n -> (n.click || n.role == "Button") && !n.disabled && n.said.any { it.equals(UNDO, ignoreCase = true) } } ?: -1
        val last = recorded.lastOrNull()
        if (view != null && offered >= 0) {
            val id = view.ids[offered]
            act(c, { c.nodeApp(id) }, STALE) { c.tap(id) }.let { if (it !is PhoneAnswer.Ok) return it }
            return undid(c, last, "pressed the app's own $UNDO")
        }
        if (last == null) return PhoneAnswer.Error("nothing done on the screen since the last screen open is left to undo; screen back goes back a screen")
        val typed = last.step.last()
        val did =
            when {
                last.step[0] == "type" || last.step[0] == "fill" -> {
                    val now = view?.nodes?.firstOrNull { it.edit && it.focused }?.text.orEmpty()
                    val before = if (last.step[0] == "type" && now.endsWith(typed)) now.dropLast(typed.length) else last.node?.text?.takeIf { it != typed }.orEmpty()
                    val put = act(c, { c.inputApp() }, NO_FIELD, refused = "the field didn't clear; tap it and fill it with \"\"") { c.fill(before) }
                    if (put !is PhoneAnswer.Ok) return put
                    if (before.isEmpty()) "cleared the field" else "put back what the field said"
                }
                last.step[0] == "set" -> {
                    val value = last.node?.range?.now ?: return PhoneAnswer.Error("it isn't known where the slider was; set it back to what it was")
                    val put = set(c, listOf(last.label ?: last.step[1], value.toString()))
                    if (put !is PhoneAnswer.Ok) return put
                    "set it back to $value"
                }
                last.was != null -> {
                    val at = view?.let { v -> last.label?.let { find(v, it, clickable = true).at } } ?: return PhoneAnswer.Error("the switch isn't on the screen any more; go back to it first")
                    if (view.switchAt(at) != last.was) {
                        val id = view.ids[at]
                        act(c, { c.nodeApp(id) }, STALE) { c.tap(id) }.let { if (it !is PhoneAnswer.Ok) return it }
                    }
                    "turned it back ${if (last.was) "on" else "off"}"
                }
                last.label?.let(AskFirst::risky) == true -> return PhoneAnswer.Error("\"${last.label}\" can't be taken back from here, and the app offers no undo")
                else -> if (c.go(ScreenPlace.Back)) "went back" else return PhoneAnswer.Error("Android didn't take back")
            }
        return undid(c, last, did)
    }

    private suspend fun undid(
        c: ScreenControl,
        last: Did?,
        did: String,
    ): PhoneAnswer {
        synchronized(recorded) { recorded.remove(last) }
        c.settle()
        val about = listOfNotNull(last?.let { "undid" to Str(it.step.joinToString(" ")) }, "did" to Str(did), "before" to Lst(recorded.takeLast(UNDO_SHOWN).map { Str(it.step.joinToString(" ")) }))
        return PhoneAnswer.Ok(Obj(about.toMap()))
    }

    private fun record(step: List<String>) =
        synchronized(recorded) {
            if (step.first() == "open") recorded.clear()
            recorded += Did(step, aim?.first, aim?.second)
            while (recorded.size > MAX_RECORDED) recorded.removeAt(0)
        }

    fun trail(): List<List<String>> = synchronized(recorded) { recorded.map { it.step.toList() } }

    private suspend fun replayable(
        c: ScreenControl,
        word: String,
        rest: List<String>,
    ): List<String> {
        suspend fun named(id: Int?): String? = id?.let { n -> c.lastIds(n) }
        val step =
            when {
                word in setOf("tap", "hold") && rest.size == 1 -> rest[0].whole()?.let { named(it)?.let { said -> listOf("text", said) } } ?: rest
                word in setOf("type", "fill", "set") && rest.size == 2 -> listOf(rest[0].whole()?.let { named(it) } ?: rest[0], rest[1])
                word == "scroll" && rest.size == 2 && rest[0] != "to" -> rest.take(1)
                else -> rest
            }
        return listOf(word) + step
    }

    private suspend fun ScreenControl.lastIds(id: Int): String? {
        val view = seen?.takeIf { v -> v.ids.indexOf(id).let { it >= 0 && (swift || v.nodes[it].pictured) } } ?: read() ?: return null
        val at = view.ids.indexOf(id).takeIf { it >= 0 } ?: return null
        aimAt(view, at)
        val node = view.nodes[at]
        return (node.label.ifEmpty { null } ?: node.said.firstOrNull())?.takeIf { it.isNotBlank() }
    }

    private fun listTasks(): PhoneAnswer {
        val t = tasks ?: return PhoneAnswer.Error(NO_TASKS)
        return PhoneAnswer.Ok(Lst(t.names().map { name -> Obj(mapOf("name" to Str(name), "steps" to Num((t.steps(name)?.size ?: 0).toDouble()))) }))
    }

    private fun saveTask(rest: List<String>): PhoneAnswer {
        val t = tasks ?: return PhoneAnswer.Error(NO_TASKS)
        val name = rest.singleOrNull()?.trim()?.takeIf(ScreenTasks::valid) ?: return PhoneAnswer.Usage(SAVE_USAGE)
        if (recorded.isEmpty()) return PhoneAnswer.Error("nothing was done on the screen to save yet; do the task with screen open, tap, type… first")
        val steps = recorded.map { it.step }
        return if (t.save(name, steps)) PhoneAnswer.Ok(Obj(mapOf("name" to Str(name), "steps" to Num(steps.size.toDouble())))) else PhoneAnswer.Error("couldn't save \"$name\"")
    }

    private fun forgetTask(rest: List<String>): PhoneAnswer {
        val t = tasks ?: return PhoneAnswer.Error(NO_TASKS)
        val name = rest.singleOrNull()?.trim() ?: return PhoneAnswer.Usage("screen forget <name>")
        return if (t.forget(name)) PhoneAnswer.Ok(null) else PhoneAnswer.Error("no saved task \"$name\"")
    }

    private suspend fun batch(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        if (rest.isEmpty()) return PhoneAnswer.Usage(DO_USAGE)
        val parsed = rest.map { step -> splitStep(step)?.takeIf { it.isNotEmpty() } ?: return PhoneAnswer.Usage(DO_USAGE) }
        val shotAfter = parsed.last().takeIf { it[0] == "shot" }
        val steps = if (shotAfter != null) parsed.dropLast(1) else parsed
        if (steps.any { it[0] in NOT_IN_DO }) return PhoneAnswer.Usage(DO_USAGE)
        for ((i, step) in steps.withIndex()) {
            deadline = now() + BUDGET_MS
            val answer = runAlone(step)
            if (answer is PhoneAnswer.Denied || answer is PhoneAnswer.Usage) return answer
            if (!answer.text.startsWith("ok")) {
                return PhoneAnswer.Error("step ${i + 1} of ${steps.size} (${rest[i]}) didn't work, so what came after it wasn't done: ${answer.text.substringAfter(": ")}")
            }
        }
        if (shotAfter != null) return shot(c, shotAfter.drop(1), gameNote(c.front()?.pkg))
        if (useGame() && c.front()?.pkg?.let { it in games } == true) return shot(c, emptyList(), mapOf("note" to Str(GAME)))
        val view = c.read() ?: return PhoneAnswer.Error(unread(c))
        if (view.nodes.isNotEmpty()) {
            games -= view.app.pkg
            return PhoneAnswer.OkJson(view.json(notesOf(view.app.pkg)))
        }
        games += view.app.pkg
        val said = "${view.app.label} lists nothing, so this is a picture of it instead" + if (useGame()) ". $GAME" else ""
        return shot(c, emptyList(), mapOf("note" to Str(said)))
    }

    private fun gameNote(pkg: String?): Map<String, Value> = if (useGame() && pkg != null && pkg in games) mapOf("note" to Str(GAME)) else emptyMap()

    private suspend fun runTask(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val t = tasks ?: return PhoneAnswer.Error(NO_TASKS)
        val name = rest.singleOrNull()?.trim() ?: return PhoneAnswer.Usage("screen run <name>: a task saved with screen save")
        val steps = t.steps(name) ?: return PhoneAnswer.Error("no saved task \"$name\"; screen tasks lists them")
        replaying = true
        try {
            for ((i, step) in steps.withIndex()) {
                var tries = 0
                var answer: PhoneAnswer
                while (true) {
                    deadline = now() + BUDGET_MS
                    answer = if (step.firstOrNull() == "run") PhoneAnswer.Usage("a task doesn't run another") else runAlone(step)
                    if (answer is PhoneAnswer.Ok || answer is PhoneAnswer.Denied || answer is PhoneAnswer.Usage || ++tries >= REPLAY_TRIES) break
                    sleep(REPLAY_STEP_MS)
                }
                if (answer !is PhoneAnswer.Ok) {
                    return PhoneAnswer.Error("task \"$name\" stopped at step ${i + 1} of ${steps.size} (${step.joinToString(" ")}): ${answer.text.substringAfter(": ").substringAfter('\n')}")
                }
            }
        } finally {
            replaying = false
        }
        return PhoneAnswer.Ok(Obj(mapOf("name" to Str(name), "steps" to Num(steps.size.toDouble()))))
    }

    private suspend fun dump(c: ScreenControl): PhoneAnswer {
        val view = c.read() ?: return PhoneAnswer.Error(unread(c))
        if (view.nodes.isEmpty()) games += view.app.pkg else games -= view.app.pkg
        val written = words(c, view) ?: return if (view.nodes.isEmpty()) PhoneAnswer.Error("${view.app.label} $BLANK") else PhoneAnswer.OkJson(view.json(notesOf(view.app.pkg)))
        return PhoneAnswer.OkJson(written.json(notesOf(view.app.pkg) + WRITTEN))
    }

    private suspend fun words(
        c: ScreenControl,
        view: ScreenView,
    ): ScreenView? = if (view.pictureOnly) c.written(view).takeIf { it !== view }?.also { seen = it } else null

    private suspend fun shot(
        c: ScreenControl,
        rest: List<String>,
        note: Map<String, Value> = emptyMap(),
    ): PhoneAnswer {
        if (rest.size > 1) return PhoneAnswer.Usage("screen shot [file]")
        val path = rest.firstOrNull()?.takeIf { it.isNotEmpty() } ?: "/tmp/screen-${now()}.jpg"
        val png = path.endsWith(".png", ignoreCase = true)
        val picture = (if (png) c.shot() else c.quickShot()) ?: return PhoneAnswer.Error("Android gave no screenshot (Android 11 or later takes them)")
        val written = save(path, picture.bytes) ?: return PhoneAnswer.Error("screen shot: can't write $path")
        synchronized(shots) {
            shots += written
            while (shots.size > MAX_SHOTS) shots.remove(shots.first())
        }
        val fields = mapOf("path" to Str(written), "width" to Num(picture.width.toDouble()), "height" to Num(picture.height.toDouble()))
        val known = c.front()?.let { notesOf(it.pkg) }.orEmpty().takeIf { it.isNotEmpty() }?.let { mapOf("notes" to Lst(it.map(::Str))) }.orEmpty()
        return PhoneAnswer.Ok(Obj(fields + note + known), picture)
    }

    private fun notesOf(pkg: String): List<String> = if (useNotes()) notes?.of(pkg).orEmpty() else emptyList()

    private suspend fun note(
        c: ScreenControl,
        word: String,
        rest: List<String>,
    ): PhoneAnswer {
        val n = notes ?: return PhoneAnswer.Error("this launcher keeps no screen notes")
        val app = c.front() ?: c.read()?.app ?: return PhoneAnswer.Error(unread(c))
        val after =
            when (word) {
                "note" -> n.add(app.pkg, rest.joinToString(" ")) ?: return PhoneAnswer.Usage(NOTE_USAGE)
                "unnote" -> rest.singleOrNull()?.toIntOrNull()?.let { n.remove(app.pkg, it) } ?: return PhoneAnswer.Usage("screen unnote <number>: one of the notes screen notes lists for the app in front, counted from 1")
                else -> if (rest.isNotEmpty()) return PhoneAnswer.Usage("screen notes: no arguments; it lists the notes for the app in front") else n.of(app.pkg)
            }
        return PhoneAnswer.Ok(Obj(mapOf("app" to Str(app.label), "notes" to Lst(after.map(::Str)))))
    }

    private suspend fun open(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val target = rest.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return PhoneAnswer.Usage(OPEN_USAGE)
        return c.open(target)?.let { PhoneAnswer.Error(it) } ?: PhoneAnswer.Ok(null)
    }

    private suspend fun press(
        c: ScreenControl,
        rest: List<String>,
        word: String,
        onNode: suspend (Int) -> Boolean,
        onPoint: suspend (Int, Int) -> Boolean,
    ): PhoneAnswer {
        val usage = "screen $word <id> | <x> <y> | <text> | text <text>: a node's id from the last dump, a point in pixels or as percentages of the screen (50% 85%), or the text on it (text 7 for a button that says 7: a number alone is an id)"
        val first = rest.firstOrNull() ?: return PhoneAnswer.Usage(usage)
        val labelled = rest.size == 2 && first == "text"
        if (rest.size == 2 && !labelled) {
            val (x, y) = point(c, rest[0], rest[1]) ?: return PhoneAnswer.Usage(usage)
            return act(c, { c.appAt(x, y) }, c.hidden()?.let(::withheld) ?: "nothing at $x,$y", sameScreen = true) { onPoint(x, y) }
        }
        if (rest.size > 2) return PhoneAnswer.Usage(usage)
        return onNamed(c, rest.last(), labelled, word, usage, onNode)
    }

    private suspend fun onNamed(
        c: ScreenControl,
        named: String,
        labelled: Boolean,
        word: String,
        usage: String,
        action: suspend (Int) -> Boolean,
        refused: String? = null,
        among: (ScreenNode) -> Boolean = { true },
    ): PhoneAnswer {
        if (named.isBlank()) return PhoneAnswer.Usage(usage)
        val id =
            named.takeUnless { labelled }?.toIntOrNull()?.let { it.takeIf { n -> n >= 0 } ?: return PhoneAnswer.Usage(usage) }
                ?: run {
                    val view = c.read() ?: return PhoneAnswer.Error(unread(c))
                    val listed = find(view, named, clickable = true, among)
                    listed.at?.let { aimAt(view, it) }
                    when (val found = if (listed == Found.None) words(c, view)?.let { find(it, named, clickable = true, among) } ?: listed else listed) {
                        is Found.One -> found.id
                        is Found.Many -> return PhoneAnswer.Error("several nodes say \"$named\": ${found.list}; $word one by its id")
                        Found.None -> return PhoneAnswer.Error(if (view.nodes.isEmpty()) "nothing can say \"$named\": $UNLISTED" else "nothing on the screen says \"$named\"")
                    }
                }
        return act(c, { c.nodeApp(id) }, STALE, refused) { action(id) }
    }

    private suspend fun set(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val value = rest.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() }
        if (rest.size != 2 || value == null) return PhoneAnswer.Usage(SET_USAGE)
        return onNamed(c, rest[0], labelled = false, "set", SET_USAGE, { c.set(it, value) }, "that's no slider that can be set; a node with a range is", among = { it.range != null })
    }

    private suspend fun zoom(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val into =
            when (rest.firstOrNull()) {
                "in" -> true
                "out" -> false
                else -> return PhoneAnswer.Usage(ZOOM_USAGE)
            }
        if (rest.size != 1 && rest.size != 3) return PhoneAnswer.Usage(ZOOM_USAGE)
        val at = rest.drop(1).map { it.whole() ?: return PhoneAnswer.Usage(ZOOM_USAGE) }
        val (x, y) = at.ifEmpty { (c.read() ?: return PhoneAnswer.Error(unread(c))).let { listOf(it.width / 2, it.height / 2) } }
        return act(c, { c.appAt(x, y) }, "nothing at $x,$y", sameScreen = true) { c.zoom(into, x, y) }
    }

    private suspend fun wait(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        if (rest.size !in 1..2 || rest[0].isBlank()) return PhoneAnswer.Usage(WAIT_USAGE)
        val seconds = rest.getOrNull(1)?.let { it.toIntOrNull()?.takeIf { s -> s in 1..WAIT_MAX_S } ?: return PhoneAnswer.Usage(WAIT_USAGE) } ?: WAIT_S
        val until = minOf(now() + seconds * 1000L, deadline)
        while (true) {
            if (c.locked()) return PhoneAnswer.Error(LOCKED)
            val view = c.read()
            if (view != null) {
                find(view, rest[0], clickable = false).at?.let { return PhoneAnswer.Ok(view.line(it)) }
                words(c, view)?.let { w -> find(w, rest[0], clickable = false).at?.let { return PhoneAnswer.Ok(w.line(it)) } }
            }
            if (now() >= until) return PhoneAnswer.Error(c.hidden()?.takeIf { view == null }?.let(::withheld) ?: "nothing said \"${rest[0]}\" within $seconds s")
            sleep(if (swift) SWIFT_STEP_MS else WAIT_STEP_MS)
        }
    }

    private fun unread(c: ScreenControl) = c.hidden()?.let(::withheld) ?: NOTHING

    private fun withheld(title: String) =
        "the window in front${if (title.isEmpty()) "" else " (\"$title\")"} keeps its contents from agents, as Android's permission dialogs do; " +
            "only the user can answer it, so ask them"

    private val Found.at: Int? get() = (this as? Found.One)?.at ?: (this as? Found.Many)?.first

    private sealed interface Found {
        data object None : Found

        data class One(
            val at: Int,
            val id: Int,
        ) : Found

        data class Many(
            val first: Int,
            val list: String,
        ) : Found
    }

    private fun find(
        view: ScreenView,
        text: String,
        clickable: Boolean,
        among: (ScreenNode) -> Boolean = { true },
    ): Found {
        val want = text.trim()
        val nodes = view.nodes.withIndex().filter { among(it.value) }
        var hits = nodes.filter { (_, n) -> n.said.any { it.equals(want, true) } }
        if (hits.isEmpty()) {
            hits = nodes.filter { (_, n) -> n.said.any { it.contains(want, true) } }
            hits.filterNot { it.value.scroll }.takeIf { it.isNotEmpty() }?.let { hits = it }
            hits = hits.sortedBy { hit -> hit.value.said.minOf { it.length } }
        }
        if (clickable && hits.size > 1) hits.filter { it.value.click || it.value.edit }.takeIf { it.isNotEmpty() }?.let { hits = it }
        return when (hits.size) {
            0 -> Found.None
            1 -> Found.One(hits[0].index, view.ids[hits[0].index])
            else -> Found.Many(hits[0].index, hits.take(MAX_LISTED).joinToString(", ") { (at, n) -> "${view.ids[at]} \"${n.said.first().take(40)}\"" })
        }
    }

    private suspend fun scroll(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        if (rest.firstOrNull() == "to") return scrollTo(c, rest.drop(1))
        val way = ScrollWay.entries.firstOrNull { it.word == rest.firstOrNull() } ?: return PhoneAnswer.Usage(SCROLL_USAGE)
        if (rest.size > 2) return PhoneAnswer.Usage(SCROLL_USAGE)
        val id = rest.getOrNull(1)?.let { it.whole() ?: return PhoneAnswer.Usage(SCROLL_USAGE) }
        val missing = if (id == null) "nothing on the screen scrolls" else "node $id doesn't scroll, nor anything around it; ${STALE.substringAfter("; ")}"
        return act(c, { c.scrollApp(id) }, missing, "it doesn't scroll further ${way.word}") { c.scroll(id, way) }
    }

    private suspend fun scrollTo(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val text = rest.singleOrNull()?.takeIf { it.isNotBlank() } ?: return PhoneAnswer.Usage(SCROLL_USAGE)
        fun found(view: ScreenView) = find(view, text, clickable = false).at?.let { PhoneAnswer.Ok(view.line(it)) }
        found(c.read() ?: return PhoneAnswer.Error(unread(c)))?.let { return it }
        var reveal = ScreenReveal.NotListed
        val asked =
            act(c, { c.scrollApp(null) }, "nothing on the screen scrolls") {
                reveal = c.reveal(text)
                true
            }
        if (asked !is PhoneAnswer.Ok) return asked
        if (reveal == ScreenReveal.NotOnThePage) return PhoneAnswer.Error("nothing on the page says \"$text\"; a section that's folded up may")
        if (reveal == ScreenReveal.Shown) {
            c.settle()
            c.read()?.let(::found)?.let { return it }
        }
        var whole = true
        for (way in listOf(ScrollWay.Down, ScrollWay.Up)) {
            var unchanged = 0
            for (turn in 1..SCROLLS_MAX) {
                if (c.locked()) return PhoneAnswer.Error(LOCKED)
                val view = c.read() ?: return PhoneAnswer.Error(unread(c))
                found(view)?.let { return it }
                if (late) return PhoneAnswer.Error("nothing says \"$text\" so far, and it took too long; run it again to go on from here")
                val moved = scroll(c, listOf(way.word))
                if (moved is PhoneAnswer.Denied) return moved
                c.settle()
                unchanged = if (c.read()?.nodes == view.nodes) unchanged + 1 else 0
                if (moved !is PhoneAnswer.Ok || unchanged == UNCHANGED_MAX) break
                if (turn == SCROLLS_MAX) whole = false
            }
        }
        if (c.locked()) return PhoneAnswer.Error(LOCKED)
        return PhoneAnswer.Error("nothing says \"$text\"" + if (whole) ", from the list's top to its end" else " within $SCROLLS_MAX scrolls, and the list goes on; its app may have a search")
    }

    private suspend fun swipe(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        if (rest.size !in 4..5) return PhoneAnswer.Usage(SWIPE_USAGE)
        val from = point(c, rest[0], rest[1]) ?: return PhoneAnswer.Usage(SWIPE_USAGE)
        val to = point(c, rest[2], rest[3]) ?: return PhoneAnswer.Usage(SWIPE_USAGE)
        val n = listOf(from.first, from.second, to.first, to.second)
        val ms = rest.getOrNull(4)?.let { it.whole() ?: return PhoneAnswer.Usage(SWIPE_USAGE) }?.toLong() ?: SWIPE_MS
        if (ms !in SWIPE_MIN_MS..SWIPE_MAX_MS) return PhoneAnswer.Usage("screen swipe: the time is $SWIPE_MIN_MS to $SWIPE_MAX_MS ms")
        return act(c, { c.appAt(n[0], n[1]) }, "nothing at ${n[0]},${n[1]}", sameScreen = true) { c.swipe(n[0] to n[1], n[2] to n[3], ms) }
    }

    private suspend fun drag(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val held = rest.lastOrNull() == HOLD
        if (rest.size != if (held) 5 else 4) return PhoneAnswer.Usage(DRAG_USAGE)
        val from = point(c, rest[0], rest[1]) ?: return PhoneAnswer.Usage(DRAG_USAGE)
        val to = point(c, rest[2], rest[3]) ?: return PhoneAnswer.Usage(DRAG_USAGE)
        return act(c, { c.appAt(from.first, from.second) }, "nothing at ${from.first},${from.second}", sameScreen = true) { c.drag(from, to, if (held) DRAG_HOLD_MS else DRAG_PRESS_MS, DRAG_MS) }
    }

    private suspend fun text(
        c: ScreenControl,
        rest: List<String>,
        word: String,
        action: (String) -> Boolean,
    ): PhoneAnswer {
        val usage = "screen $word [<id|label>] <text>: the text in quotes when it has spaces, into the field with the focus or the one named"
        val text = rest.lastOrNull()?.takeIf { rest.size <= 2 } ?: return PhoneAnswer.Usage(usage)
        if (rest.size == 2) {
            val id = rest[0].toIntOrNull()
            if (id != null && c.nodeApp(id) != null && !c.field(id)) return PhoneAnswer.Error("node $id is no text field, so nothing was typed; put a text with spaces in quotes")
            var field = -1
            val tapped =
                onNamed(c, rest[0], labelled = false, word, usage, {
                    field = it
                    c.focused(it) || c.tap(it)
                }, among = { it.edit })
            if (tapped !is PhoneAnswer.Ok) return tapped
            calm(c)
            var tries = 0
            while (!c.focused(field) && tries++ < FOCUS_TRIES) sleep(FOCUS_STEP_MS)
            if (!c.focused(field)) return PhoneAnswer.Error("${rest[0]} didn't take the focus, so nothing was typed; is it a text field?")
        }
        return act(c, { c.inputApp() }, NO_FIELD, NOT_TYPED, sameScreen = true) { action(text) }
    }

    private suspend fun key(
        c: ScreenControl,
        rest: List<String>,
    ): PhoneAnswer {
        val key = ScreenKey.entries.firstOrNull { it.word == rest.firstOrNull() } ?: return PhoneAnswer.Usage(KEY_USAGE)
        if (rest.size > 1) return PhoneAnswer.Usage(KEY_USAGE)
        var unsupported = false
        val answer =
            act(c, { c.inputApp() }, NO_FIELD, sameScreen = true) {
                val sent = c.key(key)
                unsupported = sent == null
                sent == true
            }
        val needs = if (key == ScreenKey.Enter) 11 else 13
        return if (unsupported) PhoneAnswer.Error("Android $needs or later sends ${key.word}; this phone is older") else answer
    }

    private suspend fun act(
        c: ScreenControl,
        target: suspend () -> ScreenApp?,
        missing: String,
        refused: String? = null,
        sameScreen: Boolean = false,
        action: suspend () -> Boolean,
    ): PhoneAnswer {
        val app = target() ?: return PhoneAnswer.Error(missing)
        val compare = sameScreen && !consent.granted(app)
        val before = if (compare) c.read() else null
        when (consent.ask(app)) {
            ScreenAnswer.Yes -> Unit
            ScreenAnswer.No -> return PhoneAnswer.Denied("the user was asked and said no to you using ${app.label}")
            ScreenAnswer.Unanswered -> return PhoneAnswer.Denied("the user was asked whether you may use ${app.label} and didn't answer in time; the next try asks again")
            ScreenAnswer.NotAsked -> return PhoneAnswer.Denied(OFF)
        }
        if (patient) deadline = now() + BUDGET_MS
        if (c.locked()) return PhoneAnswer.Error(LOCKED)
        if (late) return PhoneAnswer.Error(LATE)
        if (compare && c.read() != before || target()?.pkg != app.pkg) return PhoneAnswer.Error(MOVED)
        return if (action()) PhoneAnswer.Ok(null) else PhoneAnswer.Error(refused ?: "${app.label} didn't take it")
    }

    private fun global(
        rest: List<String>,
        action: () -> Boolean,
    ): PhoneAnswer {
        if (rest.isNotEmpty()) return PhoneAnswer.Usage("screen: too many arguments")
        return if (action()) PhoneAnswer.Ok(null) else PhoneAnswer.Error("Android didn't take it")
    }

    companion object {
        private val PLACES = ScreenPlace.entries.map { it.word }
        private const val UNDO = "undo"
        val WORDS = listOf("dump", "shot", "open", "tap", "hold", "scroll", "swipe", "drag", "zoom", "set", "type", "fill", "key", "enter", "wait") + PLACES + listOf("do", "save", "run", "tasks", "forget", "note", "notes", "unnote", "undo")
        private val ACTS = WORDS - setOf("dump", "shot", "wait", "do", "save", "run", "tasks", "forget", "note", "notes", "unnote", "undo")
        private val NOT_IN_DO = setOf("do", "dump", "shot", "save", "tasks", "forget", "note", "notes", "unnote", "undo")
        private const val DO_USAGE = "screen do '<step>' '<step>'…: screen commands without the word screen, each in quotes, such as do 'tap Search' 'type \"pizza near me\"' 'key enter'; runs them in order, stops at the first that doesn't work, and lists the screen after the last, or takes a picture where it lists nothing or the last step is shot"
        private const val MAX_RECORDED = 60
        private const val STEP_TEXT = 40
        private const val UNDO_SHOWN = 5
        private const val HELD = "the user paused you from the phone to do something themselves; wait until they say to go on, or ask them"
        private const val GAME =
            "Game mode: it's a game, so make each move one `do` that ends in a picture: every tap of the move (pick the cards, then play) and a last 'shot'. " +
                "Keep going from move to move without asking, and save where its buttons are with screen note so later moves skip looking for them"
        private const val REPLAY_TRIES = 8
        private const val REPLAY_STEP_MS = 1_000L
        private const val SAME_TASK_MS = 60_000L
        private const val NOTE_USAGE = "screen note <text>: a note for the app in front, such as where its buttons are (\"Play hand is at 72% 90%\"), that comes with its listings and pictures from then on"
        private const val CAUSED_MS = 2_500L
        private const val NO_TASKS = "this launcher keeps no saved screen tasks"
        private const val SAVE_USAGE = "screen save <name>: keeps what was done on the screen since the last screen open as a task, a name of letters, digits, spaces, - and _"
        private const val WAIT_S = 10
        private const val WAIT_MAX_S = 90
        private const val BUDGET_MS = 100_000L
        private const val OPEN_USAGE = "screen open <app|link>: an Android or Linux app's name, package or id, or a link such as https://…, tel:…, geo:…, settings:bluetooth"
        private const val WAIT_USAGE = "screen wait <text> [seconds]: until a node says it, $WAIT_S s unless given, at most $WAIT_MAX_S"
        private val KEY_USAGE = "screen key <key>: one of ${ScreenKey.entries.joinToString(", ") { it.word }}"
        private const val NOTHING = "nothing on the screen to read; is it on and unlocked?"
        private const val WAIT_STEP_MS = 500L
        private const val HASTY_MS = 70L
        private const val SWIFT_STEP_MS = 120L
        private const val MAX_LISTED = 6
        private const val SCROLL_USAGE = "screen scroll up|down|left|right [id] | to <text>: the list a node of the last dump is in, or the screen's biggest; to looks for a text, down to the end and then up"
        private const val SCROLLS_MAX = 25
        private const val UNCHANGED_MAX = 6
        private const val FOCUS_TRIES = 10
        private const val FOCUS_STEP_MS = 150L
        private const val SET_USAGE = "screen set <id|text> <value>: moves a slider, to a value in its range"
        private const val ZOOM_USAGE = "screen zoom in|out [<x> <y>]: two fingers around a point in pixels, or the middle of the screen"
        private const val SWIPE_USAGE = "screen swipe <x1> <y1> <x2> <y2> [ms]: a finger from one point to the other, in pixels or as percentages of the screen (50% 80% 50% 20%)"
        private const val HOLD = "hold"
        private const val DRAG_USAGE = "screen drag <x1> <y1> <x2> <y2> [hold]: a finger that takes what's at one point to the other and stops there before it lifts, in pixels or as percentages of the screen; hold presses first until it comes loose, such as an app icon"
        private const val DRAG_PRESS_MS = 100L
        private const val DRAG_HOLD_MS = 700L
        private const val DRAG_MS = 600L
        private const val UNLISTED =
            "the window in front lists nothing, like a game, so look at a picture of it (screen shot) and tap where it shows the button, " +
                "as percentages of the picture's width and height (tap 50% 85%); an intro or a \"tap to start\" screen goes on with tap 50% 50%"
        private const val SWIPE_MS = 300L
        private const val SWIPE_MIN_MS = 50L
        private const val SWIPE_MAX_MS = 5000L
        const val NOT_HERE =
            "this launcher can't see or use the screen: only the one from GitHub or F-Droid can, Google Play doesn't allow it"
        const val OFF =
            "the user hasn't let the launcher use the screen; they turn it on in the launcher's settings (permissions), " +
                "an accessibility service"
        const val LOCKED = "the phone is locked or its screen is off; the screen commands work only while the user has it unlocked"
        const val UNLISTED_MARK = "lists nothing in the window in front"
        private const val BLANK =
            "$UNLISTED_MARK; `omalauncher screen shot` shows it. A game or a drawing takes taps at points; " +
                "a dialog that ignores them is kept from agents by its app, so ask the user to answer it"
        private const val WRITTEN = "the nodes with the role Word were read off the picture; `omalauncher screen shot` shows what else is there, which takes taps at points"
        private const val STALE = "no such node on the screen any more, or it shows something else by now; run `omalauncher screen` again for fresh ids, or use the text on it if that keeps changing"
        private const val MOVED = "the screen changed while the user was asked; list it again and retry"
        private val SHOT_FILE = Regex("/tmp/screen-\\d+\\.(jpg|png)")
        private const val MAX_SHOTS = 100
        private const val STOPPED = "the user stopped this from the phone; don't go on with it unless they ask again"
        private const val LATE = "the commands before it, or the user's answer, took too long, so nothing was done; try again"
        private const val NOT_TYPED = "the field didn't take the text; one that holds a password already takes only fill"
        private const val NO_FIELD = "no text field has the focus; tap one first"
    }
}

data class ScreenStep(
    val word: String,
    val target: String?,
)

private val Enum<*>.word get() = name.lowercase()

private fun String.whole(): Int? = toIntOrNull()?.takeIf { it >= 0 }

private fun String.percent(): Double? = takeIf { it.endsWith("%") }?.dropLast(1)?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }

private fun point(
    c: ScreenControl,
    x: String,
    y: String,
): Pair<Int, Int>? {
    val px = x.percent()
    val py = y.percent()
    if (px == null && py == null) return (x.whole() ?: return null) to (y.whole() ?: return null)
    val (w, h) = c.size() ?: return null
    val ax = px?.let { (it / 100 * (w - 1)).roundToInt() } ?: x.whole() ?: return null
    val ay = py?.let { (it / 100 * (h - 1)).roundToInt() } ?: y.whole() ?: return null
    return ax to ay
}

internal fun splitStep(step: String): List<String>? {
    val words = ArrayList<String>()
    val word = StringBuilder()
    var quote: Char? = null
    var inWord = false
    for (ch in step) {
        when {
            quote != null && ch == quote -> quote = null
            quote != null -> word.append(ch)
            ch == '"' || ch == '\'' -> {
                quote = ch
                inWord = true
            }
            ch.isWhitespace() -> {
                if (inWord) words += word.toString()
                word.clear()
                inWord = false
            }
            else -> {
                word.append(ch)
                inWord = true
            }
        }
    }
    if (quote != null) return null
    if (inWord) words += word.toString()
    return words
}
