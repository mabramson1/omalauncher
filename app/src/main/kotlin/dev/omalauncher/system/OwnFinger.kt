package dev.omalauncher.system

internal class OwnFinger {
    class Down(
        val from: Long,
    ) {
        @Volatile var until = Long.MAX_VALUE
    }

    private val lately = ArrayDeque<Down>()
    private val clicks = ArrayDeque<Down>()

    @Synchronized
    fun down(at: Long): Down {
        while (lately.size >= KEPT) lately.removeFirst()
        return Down(at).also { lately += it }
    }

    @Synchronized
    fun click(at: Long): Down {
        while (clicks.size >= KEPT) clicks.removeFirst()
        return Down(at).also { clicks += it }
    }

    @Synchronized
    fun touched(
        at: Long,
        device: Int,
    ): Boolean = lately.any { at in it.from..it.until } || (device == NO_DEVICE && clicks.any { at in it.from..it.until })

    private companion object {
        const val KEPT = 24
        const val NO_DEVICE = 0
    }
}
