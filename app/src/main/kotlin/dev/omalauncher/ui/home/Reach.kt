package dev.omalauncher.ui.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style

internal class Reach(
    private val sensitivity: Float,
) {
    val flung: Float get() = 800f / sensitivity

    val action: Dp get() = 48.dp / sensitivity

    val fingers: Dp get() = 72.dp / sensitivity

    val page: Float get() = (0.5f / sensitivity).coerceAtMost(0.8f)

    fun drawer(up: Boolean): Float = if (up) 0.2f / sensitivity else 0.2f * sensitivity

    fun opens(
        at: Float,
        velocity: Float,
        fromOpen: Boolean,
        part: Float,
    ): Boolean {
        val needs = part / sensitivity
        return when {
            velocity > flung -> true
            velocity < -flung -> false
            else -> at > if (fromOpen) 1 - needs else needs
        }
    }

    companion object {
        val now get() = Reach(LauncherStyle.style[Style.GESTURE_SENSITIVITY].toFloat())
    }
}
