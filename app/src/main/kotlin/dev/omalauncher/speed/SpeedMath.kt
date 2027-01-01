package dev.omalauncher.speed

internal fun fewestFast(times: Map<Int, Long>): Int? {
    val best = times.values.minOrNull() ?: return null
    return times.filterValues { it <= best * ABOUT_AS_FAST }.keys.min()
}

internal fun helped(
    without: Long,
    with: Long,
): Boolean = with * ABOUT_AS_FAST < without

internal fun boxesAtOnce(
    picked: Int,
    hot: Boolean,
): Int = if (hot) 1 else picked

internal class FrameTally {
    class Sum(
        val frames: Int,
        val half: Double,
        val most: Double,
        val late: Double,
    )

    private val took = ArrayList<Long>()
    private var late = 0

    @Synchronized
    fun add(
        took: Long,
        due: Long,
    ) {
        this.took += took
        if (took > due) late++
    }

    @Synchronized
    fun sum(): Sum? {
        if (took.isEmpty()) return null
        val sorted = took.sorted()

        fun under(part: Double) = sorted[(sorted.size * part).toInt().coerceIn(1, sorted.size) - 1] / 1e6
        return Sum(sorted.size, under(0.5), under(0.95), 100.0 * late / sorted.size)
    }
}

internal enum class BackgroundLimit {
    None,
    Asleep,
    Restricted,
    ;

    companion object {
        private const val RARE = 40

        fun of(
            restricted: Boolean,
            bucket: Int,
        ): BackgroundLimit =
            when {
                restricted -> Restricted
                bucket >= RARE -> Asleep
                else -> None
            }
    }
}

private const val ABOUT_AS_FAST = 1.05
