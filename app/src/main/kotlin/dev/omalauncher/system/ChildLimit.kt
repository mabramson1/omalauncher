package dev.omalauncher.system

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class ChildLimit internal constructor(
    private val sdk: Int,
    private val setting: () -> String?,
    private val flag: () -> String?,
    private val now: () -> Long,
    private val stopped: () -> Boolean,
    private val tell: (what: String) -> Unit,
) {
    enum class State { None, On, Lifted }

    enum class Lifts { Nowhere, FromAComputer, InDeveloperOptions }

    var killed by mutableStateOf<String?>(null)
        private set

    private var toldAt: Long? = null

    val lifts: Lifts
        get() =
            when {
                sdk < Build.VERSION_CODES.S_V2 -> Lifts.Nowhere
                sdk < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> Lifts.FromAComputer
                else -> Lifts.InDeveloperOptions
            }

    fun read(): State =
        when {
            sdk < Build.VERSION_CODES.S -> State.None
            (setting()?.takeIf(String::isNotBlank) ?: flag())?.trim().equals(LIFTED, ignoreCase = true) -> State.Lifted
            else -> State.On
        }

    fun ended(
        what: String,
        code: Int,
    ) {
        if (code != SIGKILLED || stopped() || read() != State.On) return
        killed = what
        val at = now()
        if (toldAt?.let { at - it < TELL_AGAIN_MS } == true) return
        toldAt = at
        tell(what)
    }

    companion object {
        private const val MONITOR = "settings_enable_monitor_phantom_procs"
        private const val LIFTED = "false"
        private const val SIGKILLED = 128 + 9
        private const val TELL_AGAIN_MS = 10 * 60_000L

        const val LIFT_COMMAND = "adb shell settings put global $MONITOR $LIFTED"

        fun of(
            context: Context,
            stopped: () -> Boolean,
            tell: (what: String) -> Unit,
        ) = ChildLimit(
            Build.VERSION.SDK_INT,
            setting = { runCatching { Settings.Global.getString(context.contentResolver, MONITOR) }.getOrNull() },
            flag = { systemProperty("persist.sys.fflag.override.$MONITOR") },
            now = System::currentTimeMillis,
            stopped = stopped,
            tell = tell,
        )

        @SuppressLint("PrivateApi")
        private fun systemProperty(name: String): String? =
            runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as? String }.getOrNull()?.takeIf(String::isNotEmpty)
    }
}
