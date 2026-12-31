package dev.omalauncher.page

internal class RestsAway(
    private val later: (Long, () -> Unit) -> () -> Unit,
    private val wanted: () -> Boolean,
    private val busy: () -> Boolean,
    private val rest: () -> Unit,
) {
    private var drop: (() -> Unit)? = null

    fun left() {
        back()
        if (!wanted()) return
        drop =
            later(AFTER_MS) {
                drop = null
                if (busy()) left() else if (wanted()) rest()
            }
    }

    fun back() {
        drop?.invoke()
        drop = null
    }

    companion object {
        const val AFTER_MS = 60_000L
    }
}
