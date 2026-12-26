package dev.omalauncher.hidden

import android.annotation.SuppressLint
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Display
import androidx.annotation.RequiresApi

@SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class HiddenPower(
    private val display: Display,
    private val shell: String,
) {
    private val type = Class.forName("android.os.IPowerManager")

    private val manager: Any = Class.forName("android.os.IPowerManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "power"))!!

    private val touched = type.getMethod("userActivity", INT, LONG, INT, INT)

    private val shines = runCatching { type.getMethod("isDisplayInteractive", INT) }.getOrNull()

    private val wakes = runCatching { type.getMethod("wakeUpWithDisplayId", LONG, INT, String::class.java, String::class.java, INT) }.getOrNull()

    val canWake get() = wakes != null

    fun on(): Boolean = if (shines != null) shines.invoke(manager, display.displayId) == true else display.state != Display.STATE_OFF

    fun keepOn(): Boolean {
        if (on()) {
            touched.invoke(manager, display.displayId, SystemClock.uptimeMillis(), OTHER_ACTIVITY, 0)
            return true
        }
        val wake = wakes ?: return false
        wake.invoke(manager, SystemClock.uptimeMillis(), WAKE_FOR_AN_APP, "omalauncher:hidden", shell, display.displayId)
        val until = SystemClock.uptimeMillis() + WAKING_MS
        while (!on() && SystemClock.uptimeMillis() < until) SystemClock.sleep(STEP_MS)
        SystemClock.sleep(DRAWN_MS)
        return on()
    }

    private companion object {
        val INT: Class<Int> = Int::class.javaPrimitiveType!!
        val LONG: Class<Long> = Long::class.javaPrimitiveType!!
        const val OTHER_ACTIVITY = 0
        const val WAKE_FOR_AN_APP = 2
        const val WAKING_MS = 1_000L
        const val STEP_MS = 40L
        const val DRAWN_MS = 400L
    }
}
