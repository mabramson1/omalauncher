package dev.omalauncher.widgets

import dev.omalauncher.page.Trim
import dev.omalauncher.widgets.lang.NO_LIVE_LINK
import dev.omalauncher.widgets.lang.OwlKind
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

internal const val LIVE_PREFIX = "live-"

internal fun liveAppPanelName(key: String) = LIVE_PREFIX + "panel-" + key.substringAfter(':').substringBefore('/') + ".owl"

internal fun liveAppFile(
    kind: OwlKind,
    label: String,
    key: String,
    trimTop: Double = 0.0,
    trimBottom: Double = 0.0,
): String {
    val name = label.filterNot { it in "\"\\$" || it.isISOControl() }.trim().ifEmpty { "app" }
    val shape =
        when (kind) {
            OwlKind.Panel -> listOf("keyboard: false")
            OwlKind.Face -> listOf("padding: 0")
            else -> listOf("size: 6x7", "minSize: 2x2", "padding: 0")
        }
    val crop = listOf("trimTop" to trimTop, "trimBottom" to trimBottom).filter { it.second > 0 }.joinToString("") { (side, part) -> " $side: ${plainNumber(part)};" }
    val lines =
        shape +
            listOf(
                "",
                "meta { owl: ${if (crop.isEmpty()) 36 else DRESSED_LEVEL} }",
                "",
                "// The app itself, running in here. zoom makes everything in it bigger or smaller.",
                "LiveApp {$crop app: \"$key\"; zoom: 1; fill: true }",
            )
    return "${kind.word} \"$name\" {\n" + lines.joinToString("\n") { if (it.isEmpty()) it else "  $it" } + "\n}\n"
}

internal fun steppedZoom(
    now: Double,
    up: Boolean,
): Double? {
    val at = ZOOMS.indexOfFirst { it >= now - 0.001 }.takeIf { it >= 0 } ?: ZOOMS.lastIndex
    return ZOOMS.getOrNull(if (up) at + 1 else at - 1)
}

internal fun liveAppValue(
    file: String,
    name: String,
): String? = property(file, name)?.let { file.substring(it.value).removeSurrounding("\"") }

internal fun liveAppWith(
    file: String,
    name: String,
    value: String?,
): String? {
    val opens = NODE.find(file)?.groups?.get(1)?.range ?: return null
    val found = property(file, name)
    val changed =
        when {
            value == null -> found?.let { file.removeRange(it.whole) } ?: file
            found == null -> file.replaceRange(opens, "{ $name: $value;")
            else -> file.replaceRange(found.value, value)
        }
    if (value == null || name in FIRST_PROPERTIES) return changed
    return LEVEL.find(changed)?.groups?.get(1)?.let { changed.replaceRange(it.range, "${maxOf(it.value.toInt(), DRESSED_LEVEL)}") } ?: changed
}

internal fun steppedTrim(
    file: String,
    side: String,
    up: Boolean,
): String? {
    fun steps(name: String) = ((liveAppValue(file, name)?.toDoubleOrNull() ?: 0.0) / TRIM_STEP).roundToInt()
    val next = steps(side) + if (up) 1 else -1
    val most = (Trim.MOST / TRIM_STEP).roundToInt() - steps(OPPOSITE.getValue(side))
    if (next < 0 || (up && next > most)) return null
    return liveAppWith(file, side, if (next == 0) null else plainNumber(next * TRIM_STEP))
}

internal fun plainNumber(value: Double): String = BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

internal fun cleanLink(typed: String): String? {
    val written =
        typed.trim().filterNot { it.isISOControl() }.map { if (it.isWhitespace() || it in "{}\"\\") "%%%02X".format(it.code) else "$it" }.joinToString("")
    val scheme = SCHEME.find(written)?.groupValues?.get(1)?.lowercase()?.takeIf { '.' !in it }
    return when {
        scheme != null -> written.takeIf { scheme !in NO_LIVE_LINK }
        DOMAIN.containsMatchIn(written) -> "https://$written"
        else -> null
    }
}

private class Property(
    val whole: IntRange,
    val value: IntRange,
)

private fun property(
    file: String,
    name: String,
): Property? {
    val body = NODE.find(file)?.groups?.get(2)?.range ?: return null
    return PROPERTY.findAll(file, body.first).takeWhile { it.range.first <= body.last }.firstOrNull { it.groupValues[1] == name }?.let { Property(it.range, it.groups[2]!!.range) }
}

private val NODE = Regex("""\bLiveApp\s*(\{)([^{}]*)\}""")
private val PROPERTY = Regex("""\s*(\w+)\s*:\s*("[^"]*"|[^\s;"{}]+)\s*;?""")
private val LEVEL = Regex("""\bowl:\s*(\d+)""")
private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):.")
private val DOMAIN = Regex("""^[^/\s.]+(\.[^/\s.]+)+(/|:|\?|$)""")
private val FIRST_PROPERTIES = setOf("app", "zoom")
private const val DRESSED_LEVEL = 37
private const val TRIM_STEP = 0.05
private val OPPOSITE = mapOf("trimTop" to "trimBottom", "trimBottom" to "trimTop", "trimLeft" to "trimRight", "trimRight" to "trimLeft")

private val ZOOMS = listOf(0.4, 0.5, 0.6, 0.7, 0.85, 1.0, 1.15, 1.3, 1.5, 1.75, 2.0)
