package dev.omalauncher.page

internal class Parked {
    private var since: Long? = null
    private var settles = SETTLES_MS
    private var active: Map<Int, Long> = emptyMap()

    @Synchronized
    fun away(
        now: Long,
        has: Map<Int, Long>,
        loaded: Boolean,
    ) {
        since = now
        settles = if (loaded) SETTLES_MS else STILL_LOADING_MS
        active = has
    }

    @Synchronized
    fun outAgain() {
        since = null
    }

    @Synchronized
    fun stirred(
        now: Long,
        task: Int?,
        has: () -> Map<Int, Long>,
    ): Int? {
        val from = since ?: return null
        val before = active
        active = has()
        if (now - from < settles) return null
        return task ?: active.entries.firstOrNull { (id, at) -> at > (before[id] ?: 0) }?.key
    }

    companion object {
        const val SETTLES_MS = 3_000L
        const val STILL_LOADING_MS = 60_000L
    }
}
