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

internal class FrameTally(
    private val every: Long = 0,
) {
    class Sum(
        val frames: Int,
        val half: Double,
        val most: Double,
        val late: Double,
        val skipped: Int,
        val main: Double,
        val render: Double,
        val gpu: Double,
    )

    private val took = ArrayList<Long>()
    private val main = ArrayList<Long>()
    private val render = ArrayList<Long>()
    private val gpu = ArrayList<Long>()
    private val vsyncs = ArrayList<Long>()
    private var late = 0

    @Synchronized
    fun add(
        took: Long,
        due: Long,
        vsync: Long,
        main: Long,
        render: Long,
        gpu: Long,
    ) {
        this.took += took
        this.main += main
        this.render += render
        this.gpu += gpu
        vsyncs += vsync
        if (took > due) late++
    }

    @Synchronized
    fun sum(): Sum? {
        if (took.isEmpty()) return null
        return Sum(took.size, took.under(0.5), took.under(0.95), 100.0 * late / took.size, skipped(), main.under(0.5), render.under(0.5), gpu.under(0.5))
    }

    private fun List<Long>.under(part: Double) = sorted()[(size * part).toInt().coerceIn(1, size) - 1] / 1e6

    private fun skipped(): Int =
        if (every <= 0) {
            0
        } else {
            vsyncs.sorted().zipWithNext { a, b -> (b - a + every / 2) / every - 1 }.filter { it in 1..STILL_MOVING }.sum().toInt()
        }

    private companion object {
        const val STILL_MOVING = 24L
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
