package dev.omalauncher.skydive

data class Mark(
    val shape: Shape,
    val area: List<Int>,
    val to: List<Int>? = null,
    val label: String? = null,
) {
    enum class Shape { Circle, Box, Arrow, Underline, Text, Number }

    companion object {
        fun shape(word: String): Shape = Shape.entries.firstOrNull { it != Shape.Number && it.name.equals(word.trim(), ignoreCase = true) } ?: Shape.Circle
    }
}
