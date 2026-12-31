package dev.omalauncher.ui.home

import android.view.KeyEvent
import android.view.MotionEvent

internal enum class PenClick(
    private val key: Int,
) {
    Once(KeyEvent.KEYCODE_BUTTON_15),
    Twice(KeyEvent.KEYCODE_BUTTON_16),
    ;

    companion object {
        fun of(key: Int): PenClick? = entries.firstOrNull { it.key == key }
    }
}

internal fun penPresses(
    action: Int,
    tool: Int,
    buttons: Int,
): Boolean = tool == MotionEvent.TOOL_TYPE_STYLUS && (action == SAMSUNG_PEN_DOWN || (action == MotionEvent.ACTION_DOWN && buttons and PEN_BUTTONS != 0))

private const val PEN_BUTTONS = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY
private const val SAMSUNG_PEN_DOWN = 211
