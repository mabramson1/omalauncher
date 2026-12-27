package dev.omalauncher.voice

import java.util.Locale

internal class OmaLog(
    private val now: () -> Long,
    private val clock: () -> String,
) {
    private val lines = ArrayDeque<String>()
    private val signs = ArrayList<Long>()
    private val words = ArrayList<Long>()
    private val sounds = ArrayList<Long>()
    private val turns = ArrayList<Long>()
    private var askedAt = 0L
    private var signed = false
    private var wrote = false
    private var sounded = false

    val empty: Boolean @Synchronized get() = lines.isEmpty()

    @Synchronized
    fun note(text: String) {
        lines += clock() + "  " + (if (askedAt == 0L) "" else "+%.1f s  ".format(Locale.ROOT, (now() - askedAt) / 1000.0)) + text.replace('\n', ' ').take(MAX_LINE)
        while (lines.size > MAX_LINES) lines.removeFirst()
    }

    @Synchronized
    fun asked(
        text: String,
        typed: Boolean,
    ) {
        askedAt = 0
        note(if (typed) "you typed ${text.length} letters" else "you: $text")
        askedAt = now()
        signed = false
        wrote = false
        sounded = false
    }

    @Synchronized
    fun sign(model: String? = null) {
        if (askedAt == 0L || signed) return
        signed = true
        signs += now() - askedAt
        note("the agent started" + model?.takeIf { it.isNotBlank() }?.let { ", on $it" }.orEmpty())
    }

    @Synchronized
    fun wrote(model: String? = null) {
        sign(model)
        if (askedAt == 0L || wrote) return
        wrote = true
        words += now() - askedAt
        note("first words of the reply")
    }

    @Synchronized
    fun sounded() {
        if (askedAt == 0L || sounded) return
        sounded = true
        sounds += now() - askedAt
        note("first sound")
    }

    @Synchronized
    fun ended(how: String) {
        if (askedAt == 0L) return
        turns += now() - askedAt
        note(how)
        askedAt = 0
    }

    @Synchronized
    fun text(about: String): String =
        buildString {
            appendLine("Oma's log")
            appendLine(about)
            appendLine("agent starts after you: ${sum(signs)}")
            appendLine("first words after you: ${sum(words)}")
            appendLine("first sound after you: ${sum(sounds)}")
            appendLine("whole answer: ${sum(turns)}")
            appendLine()
            lines.forEach(::appendLine)
        }

    private fun sum(all: List<Long>): String {
        if (all.isEmpty()) return "none"
        val sorted = all.sorted()
        return "%d×, typically %.1f s, slowest %.1f s".format(Locale.ROOT, all.size, sorted[sorted.size / 2] / 1000.0, sorted.last() / 1000.0)
    }

    private companion object {
        const val MAX_LINES = 800
        const val MAX_LINE = 200
    }
}
