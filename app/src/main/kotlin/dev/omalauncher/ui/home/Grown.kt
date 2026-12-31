package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp

internal fun grown(
    from: Rect,
    whole: Rect,
    by: Float,
): Rect {
    val start = if (from.isEmpty) Rect(whole.center - Offset(whole.width / 20, whole.height / 20), whole.size / 10f) else from
    return lerp(start, whole, by)
}
