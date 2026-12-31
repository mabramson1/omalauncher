package dev.omalauncher.system

internal class VolumeKeys(
    private val later: (Long, () -> Unit) -> () -> Unit,
    private val lower: () -> Unit,
    private val stop: () -> Unit,
    private val talk: (Boolean) -> Unit,
) {
    private var held = false
    private var talking = false
    private var stopped = false
    private var dropHold: (() -> Unit)? = null
    private var dropLower: (() -> Unit)? = null

    fun down() {
        if (held) return
        held = true
        val once = dropLower
        dropLower = null
        if (once != null) {
            once()
            stopped = true
            stop()
            return
        }
        dropHold =
            later(HOLD_MS) {
                dropHold = null
                talking = true
                talk(true)
            }
    }

    fun up() {
        if (!held) return
        held = false
        dropHold?.invoke()
        dropHold = null
        when {
            stopped -> stopped = false
            talking -> quiet()
            else ->
                dropLower =
                    later(TWICE_MS) {
                        dropLower = null
                        lower()
                    }
        }
    }

    fun reset() {
        dropHold?.invoke()
        dropLower?.invoke()
        dropHold = null
        dropLower = null
        held = false
        stopped = false
        if (talking) quiet()
    }

    private fun quiet() {
        talking = false
        talk(false)
    }

    private companion object {
        const val HOLD_MS = 450L
        const val TWICE_MS = 300L
    }
}
