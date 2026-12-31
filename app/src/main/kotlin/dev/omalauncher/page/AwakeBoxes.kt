package dev.omalauncher.page

internal class AwakeBoxes<T : Any>(
    private val most: () -> Int,
    private val idleAfter: () -> Long?,
) {
    private class Use(
        var active: Long,
        var touched: Long? = null,
    )

    private val inSight = LinkedHashMap<T, Use>()

    fun inSight(
        box: T,
        at: Long,
    ) {
        inSight.getOrPut(box) { Use(at) }.active = at
    }

    fun gone(box: T) {
        inSight.remove(box)
    }

    fun touched(
        box: T,
        at: Long,
    ) {
        homeTouched(at)
        inSight[box]?.let {
            it.active = at
            it.touched = at
        }
    }

    fun homeTouched(at: Long) {
        for (use in inSight.values) if (!use.idles(at)) use.active = at
    }

    private fun Use.idles(at: Long): Boolean = idleAfter()?.let { at - active >= it } == true

    fun asleep(at: Long): Set<T> {
        val (idle, running) = inSight.entries.partition { it.value.idles(at) }
        val limit = most()
        val over = if (limit <= 0) emptyList() else running.sortedByDescending { it.value.touched ?: Long.MIN_VALUE }.drop(limit)
        return (idle + over).mapTo(HashSet()) { it.key }
    }

    fun nextAt(at: Long): Long? {
        val after = idleAfter() ?: return null
        return inSight.values.map { it.active + after }.filter { it > at }.minOrNull()
    }
}
