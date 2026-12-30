package dev.omalauncher.widgets

import dev.omalauncher.widgets.lang.OwlKind

internal const val LIVE_PREFIX = "live-"

internal fun liveAppPanelName(key: String) = LIVE_PREFIX + "panel-" + key.substringAfter(':').substringBefore('/') + ".owl"

internal fun liveAppFile(
    kind: OwlKind,
    label: String,
    key: String,
): String {
    val name = label.filterNot { it in "\"\\$" || it.isISOControl() }.trim().ifEmpty { "app" }
    val shape =
        when (kind) {
            OwlKind.Panel -> listOf("keyboard: false")
            OwlKind.Face -> listOf("padding: 0")
            else -> listOf("size: 6x7", "minSize: 2x2", "padding: 0")
        }
    val lines =
        shape +
            listOf(
                "",
                "meta { owl: 36 }",
                "",
                "// The app itself, running in here. zoom makes everything in it bigger or smaller.",
                "LiveApp { app: \"$key\"; zoom: 1; fill: true }",
            )
    return "${kind.word} \"$name\" {\n" + lines.joinToString("\n") { if (it.isEmpty()) it else "  $it" } + "\n}\n"
}

internal fun zoomedLiveApp(
    file: String,
    up: Boolean,
): String? {
    val found = ZOOM.find(file) ?: return null
    val now = found.groupValues[2].toDoubleOrNull() ?: return null
    val at = ZOOMS.indexOfFirst { it >= now - 0.001 }.takeIf { it >= 0 } ?: ZOOMS.lastIndex
    val next = ZOOMS.getOrNull(if (up) at + 1 else at - 1) ?: return null
    return file.replaceRange(found.range, found.groupValues[1] + next.toString().removeSuffix(".0"))
}

private val ZOOM = Regex("""(LiveApp\s*\{[^}]*?\bzoom:\s*)([\d.]+)""")

private val ZOOMS = listOf(0.4, 0.5, 0.6, 0.7, 0.85, 1.0, 1.15, 1.3, 1.5, 1.75, 2.0)
