package dev.omalauncher.widgets

import dev.omalauncher.widgets.lang.LIVE_BACKGROUND
import dev.omalauncher.widgets.lang.sha256Hex

internal fun taskButtonName(task: String): String {
    val plain = task.trim().lowercase().replace(SPACES, " ")
    val word = plain.replace(ODD, "-").trim('-').take(MOST_LETTERS).trim('-')
    return listOf("task", word, sha256Hex(plain.toByteArray()).take(6)).filter(String::isNotEmpty).joinToString("-") + ".owl"
}

internal fun taskButtonFile(task: String): String {
    val name = owlText(task)
    val lines =
        listOf(
            "size: 3x1",
            "minSize: 1x1",
            "",
            "meta { owl: 35 }",
            "",
            "// Does the phone task you showed Skydive. The name has to stay the task's own.",
            "onTap: { haptic(\"light\"); orb(\"task\", $name) }",
            "",
            "Row {",
            "  gap: 8",
            "  align: center",
            "  fill: true",
            "  Text { text: \"›\"; color: accent; bold: true }",
            "  Text { text: $name; maxLines: 2; weight: 1 }",
            "}",
        )
    return "widget $name {\n" + lines.joinToString("\n") { if (it.isEmpty()) it else "  $it" } + "\n}\n"
}

internal fun backgroundScreenFile(): String =
    """
    widget "Skydive's background screen" {
      size: 4x5
      minSize: 2x2
      padding: 0

      meta { owl: 37 }

      // The screen Skydive works on in the background, live while it works. Tap it to see it large.
      LiveApp { app: "$LIVE_BACKGROUND"; fill: true }
    }
    """.trimIndent() + "\n"

private fun owlText(text: String): String = '"' + text.trim().map { if (it == '\\' || it == '"' || it == '$') "\\$it" else if (it.isISOControl()) " " else "$it" }.joinToString("") + '"'

private val SPACES = Regex("\\s+")
private val ODD = Regex("[^a-z0-9]+")
private const val MOST_LETTERS = 40
