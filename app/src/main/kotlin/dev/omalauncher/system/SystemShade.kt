package dev.omalauncher.system

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.util.Log

internal enum class SystemShade(
    val action: String,
    private val method: String,
    private val accessibilityAction: Int,
) {
    Notifications("notifications", "expandNotificationsPanel", AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS),
    QuickSettings("quick-settings", "expandSettingsPanel", AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS),
    ;

    @SuppressLint("WrongConstant")
    fun open(
        context: Context,
        perform: (Int) -> Boolean,
    ): Boolean {
        if (perform(accessibilityAction)) return true
        return runCatching {
            val service = checkNotNull(context.getSystemService("statusbar"))
            service.javaClass.getMethod(method).invoke(service)
        }.onFailure { Log.w("SystemShade", "can't open $action", it) }.isSuccess
    }

    companion object {
        const val SPLIT = "split-shade"

        fun forAction(action: String): SystemShade? = entries.firstOrNull { it.action == action }

        fun forSwipe(
            choice: String,
            startedOnRight: Boolean,
        ): SystemShade? = if (choice != SPLIT) forAction(choice) else if (startedOnRight) QuickSettings else Notifications

        fun startsOnRight(
            x: Float,
            width: Int,
        ): Boolean = width > 0 && x >= width / 2f
    }
}
