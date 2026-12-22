package dev.omalauncher.system

internal class OwnFinger {
    class Down(
        val from: Long,
    ) {
        @Volatile var until = Long.MAX_VALUE
    }

    private val lately = ArrayDeque<Down>()

    @Synchronized
    fun down(at: Long): Down {
        while (lately.size >= KEPT) lately.removeFirst()
        return Down(at).also { lately += it }
    }

    @Synchronized
    fun touched(at: Long): Boolean = lately.any { at in it.from..it.until }

    private companion object {
        const val KEPT = 24
    }
}
