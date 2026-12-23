package dev.omalauncher.system

internal class Stirring {
    data class Source(
        val window: Int,
        val view: String,
        val kind: Int,
    )

    private class Run(
        val from: Long,
    ) {
        var last = from
    }

    private val runs = LinkedHashMap<Source, Run>()
    private val acts = ArrayDeque<Long>()

    @Volatile var at = 0L
        private set

    @Volatile var newsAt = 0L
        private set

    @Synchronized
    fun acted(now: Long) {
        while (acts.size >= KEPT) acts.removeFirst()
        acts += now
    }

    @Synchronized
    fun changed(
        now: Long,
        by: Source? = null,
    ) {
        at = now
        if (by == null || !goesOnByItself(by, now)) newsAt = now
    }

    private fun goesOnByItself(
        by: Source,
        now: Long,
    ): Boolean {
        val run = runs[by]?.takeIf { now - it.last <= GAP_MS }
        if (run == null) {
            runs.remove(by)
            while (runs.size >= KEPT) runs.remove(runs.keys.first())
            runs[by] = Run(now)
            return false
        }
        run.last = now
        return now - run.from >= if (acts.any { run.from in it - BEFORE_MS..it + AFTER_MS }) CAUSED_MS else BY_ITSELF_MS
    }

    private companion object {
        const val KEPT = 32
        const val GAP_MS = 250L
        const val BY_ITSELF_MS = 800L
        const val CAUSED_MS = 3_000L
        const val BEFORE_MS = 500L
        const val AFTER_MS = 700L
    }
}
