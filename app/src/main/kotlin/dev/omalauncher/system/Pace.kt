package dev.omalauncher.system

internal class Pace(
    private val everyMs: Long,
    private val now: () -> Long,
) {
    private var at: Long? = null

    fun left(): Long = at?.let { (it + everyMs - now()).coerceAtLeast(0) } ?: 0

    fun took() {
        at = now()
    }
}
