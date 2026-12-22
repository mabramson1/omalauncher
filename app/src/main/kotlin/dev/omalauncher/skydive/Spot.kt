package dev.omalauncher.skydive

internal object Spot {
    const val ASKS = "it came to something to ask the user about first: "

    fun place(text: String): Pair<Float, Float>? {
        val parts = text.trim().split(Regex("[\\s,]+"))
        if (parts.size != 2 || parts.any { !PERCENT.matches(it) }) return null
        val (x, y) = parts.map { it.dropLast(1).toFloat() / 100 }
        return (x to y).takeIf { x <= 1f && y <= 1f }
    }

    fun percent(part: Float): String = "${(part * 1000).toInt() / 10f}%"

    private val PERCENT = Regex("\\d{1,3}(\\.\\d+)?%")
}
