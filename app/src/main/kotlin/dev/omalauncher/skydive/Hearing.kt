package dev.omalauncher.skydive

import dev.omalauncher.voice.Patience

internal class Hearing(
    private val now: () -> Long,
    private val later: (Long, () -> Unit) -> () -> Unit,
    private val speaking: () -> Boolean,
    private val take: (text: String, saidAt: Long) -> Unit,
) {
    enum class Settles { Now, Soon, Usual }

    private val pieces = ArrayList<String>()
    private var began = 0L
    private var lastAt = 0L
    private var rest = 0L
    private var drop: (() -> Unit)? = null

    val soFar: String get() = pieces.joinToString(" ")

    fun piece(
        text: String,
        saidAt: Long,
        settles: Settles,
        goesOn: Boolean = false,
    ) {
        if (text.isBlank() && pieces.isEmpty()) return
        if (settles == Settles.Now && !goesOn) {
            clear()
            return take(text, saidAt)
        }
        if (pieces.isEmpty()) began = now()
        if (text.isNotBlank()) pieces += text.trim()
        lastAt = saidAt
        rest = if (goesOn) GOES_ON_MS else if (pieces.size == 1 && settles == Settles.Soon) SOON_MS + PAUSED_MS else Patience.rest(soFar, USUAL_MS)
        waitFor(saidAt + rest - now())
    }

    fun clear() {
        drop?.invoke()
        drop = null
        pieces.clear()
    }

    private fun waitFor(ms: Long) {
        drop?.invoke()
        drop = later(ms.coerceAtLeast(0), ::due)
    }

    private fun due() {
        drop = null
        if (speaking() && now() - began < MOST_MS) return waitFor(AGAIN_MS)
        val whole = soFar
        clear()
        take(whole, lastAt)
    }

    companion object {
        const val MOST_MS = 45_000L
        private const val PAUSED_MS = 250L
        private const val SOON_MS = 300L
        private const val USUAL_MS = 900L
        private const val GOES_ON_MS = 4_000L
        private const val AGAIN_MS = 100L
    }
}
