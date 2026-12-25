package dev.omalauncher.skydive

internal class SkydiveLog(
    private val now: () -> Long,
) {
    private val lines = ArrayDeque<String>()
    private var began = 0L
    private val thinking = ArrayList<Long>()
    private val acting = ArrayList<Long>()
    private val replying = ArrayList<Long>()
    private val deciding = ArrayList<Long>()
    private var errands = 0
    private var instant = 0
    private var userAt = 0L
    private var answeredAt = 0L

    @Synchronized
    fun start(about: String) {
        lines.clear()
        thinking.clear()
        acting.clear()
        replying.clear()
        deciding.clear()
        errands = 0
        instant = 0
        userAt = 0
        answeredAt = 0
        began = now()
        add(about)
    }

    @Synchronized
    fun add(text: String) {
        val ms = now() - began
        lines += "%d:%02d.%d  %s".format(ms / 60_000, ms / 1000 % 60, ms % 1000 / 100, text.replace('\n', ' ').take(MAX_LINE))
        while (lines.size > MAX_LINES) lines.removeFirst()
    }

    @Synchronized
    fun userSpoke(text: String) {
        userAt = now()
        answeredAt = 0
        add("you: ${text.trim()}")
    }

    @Synchronized
    fun replied(what: String) {
        if (userAt == 0L) return
        val ms = now() - userAt
        userAt = 0
        replying += ms
        add("first $what $ms ms after your last word")
    }

    @Synchronized
    fun called(text: String) {
        val wait = if (answeredAt == 0L) null else now() - answeredAt
        answeredAt = 0
        wait?.let(thinking::add)
        add("asked: $text" + if (wait == null) "" else " ($wait ms after the last result)")
    }

    @Synchronized
    fun acted(
        text: String,
        ms: Long,
    ) {
        acting += ms
        answeredAt = now()
        add("$text in $ms ms")
    }

    @Synchronized
    fun quick(
        text: String,
        ms: Long,
    ) {
        instant++
        add("instant: $text in $ms ms")
    }

    @Synchronized
    fun decided(
        ms: Long,
        by: String,
    ) {
        deciding += ms
        add("fast hands: first step after $ms ms ($by)")
    }

    @Synchronized
    fun did(step: String) {
        errands++
        add("fast hands: $step")
    }

    @Synchronized
    fun text(): String =
        buildString {
            appendLine("Skydive session log")
            appendLine("first reply after you spoke: ${sum(replying)}")
            appendLine("Gemini deciding between steps: ${sum(thinking)}")
            appendLine("phone doing a step: ${sum(acting)}")
            appendLine("fast hands deciding: ${sum(deciding)}, for $errands steps")
            appendLine("instant commands: $instant")
            appendLine()
            lines.forEach(::appendLine)
        }

    private fun sum(all: List<Long>): String {
        if (all.isEmpty()) return "none"
        val sorted = all.sorted()
        return "${all.size}×, typically ${sorted[sorted.size / 2]} ms, slowest ${sorted.last()} ms"
    }

    private companion object {
        const val MAX_LINES = 1_500
        const val MAX_LINE = 300
    }
}
