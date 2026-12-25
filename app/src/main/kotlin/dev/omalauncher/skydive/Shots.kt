package dev.omalauncher.skydive

import android.os.SystemClock
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal suspend fun ScreenControl.stillShot(
    numbers: ScreenView?,
    lastActed: () -> Long,
): Errand.Shot? =
    withContext(Dispatchers.Default) {
        var picture = look(SHOT_EDGE) ?: return@withContext null
        var glimpse = Frames.glimpse(picture)
        for (again in 1..STILL_LOOKS) {
            if (SystemClock.uptimeMillis() - lastActed() > MOVES_MS) break
            delay(STILL_LOOK_MS)
            val next = look(SHOT_EDGE) ?: break
            val then = Frames.glimpse(next)
            val moved = Frames.changed(glimpse, then)
            picture = next
            glimpse = then
            if (moved < STILL_PERCENT) break
        }
        Errand.Shot(Painter.jpeg(picture, numbers, SHOT_QUALITY), glimpse, picture, numbered = numbers != null)
    }

internal const val SHOT_EDGE = 1568
private const val SHOT_QUALITY = 80
private const val STILL_LOOKS = 2
private const val STILL_LOOK_MS = 350L
private const val MOVES_MS = 1_500L
private const val STILL_PERCENT = 2
