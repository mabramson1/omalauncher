package dev.omalauncher.skydive

internal class Unanswered(
    private val now: () -> Long,
) {
    class Due(
        val said: String,
        val times: Int,
    )

    private var said: String? = null
    private var since = 0L
    private var times = 0

    fun ask(said: String) {
        this.said = said
        since = now()
        times = 0
    }

    fun settle() {
        said = null
    }

    fun due(
        busy: Boolean,
        after: Long,
    ): Due? {
        val waits = said ?: return null
        if (busy) since = now()
        if (now() - since < after) return null
        since = now()
        return Due(waits, ++times)
    }
}
