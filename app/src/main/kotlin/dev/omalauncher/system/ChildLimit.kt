package dev.omalauncher.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

internal class ChildLimit(
    private val phone: Phone,
    private val now: () -> Long,
    private val tell: (what: String) -> Unit,
) {
    enum class State { On, Lifted, None }

    interface Phone {
        val sdk: Int

        var undoTo: String?

        fun setting(): String?

        fun flag(): String?

        fun mayWrite(): Boolean

        fun write(value: String?)
    }

    class Kill(
        val what: String,
        val at: Long,
    )

    var expected: () -> Boolean = { false }

    var last by mutableStateOf<Kill?>(null)
        private set

    private var toldAt: Long? = null

    val canLift: Boolean get() = phone.sdk >= Build.VERSION_CODES.S_V2 && phone.mayWrite()

    val canUndo: Boolean get() = phone.undoTo != null && phone.mayWrite()

    fun read(): State =
        when {
            phone.sdk < Build.VERSION_CODES.S -> State.None
            (phone.setting()?.takeIf(String::isNotBlank) ?: phone.flag())?.trim().equals(LIFTED, ignoreCase = true) -> State.Lifted
            else -> State.On
        }

    fun lift(): Boolean {
        if (!canLift) return false
        val before = phone.setting()
        if (!wrote(LIFTED)) return false
        phone.undoTo = before ?: UNSET
        return true
    }

    fun undo(): Boolean = canUndo && wrote(phone.undoTo?.takeIf { it != UNSET }).also { if (it) phone.undoTo = null }

    private fun wrote(value: String?): Boolean = runCatching { phone.write(value) }.isSuccess && phone.setting() == value

    fun ended(
        what: String,
        code: Int,
    ) {
        if (code != KILLED || expected() || read() != State.On) return
        val at = now()
        last = Kill(what, at)
        if (toldAt?.let { at - it < TELL_AGAIN_MS } == true) return
        toldAt = at
        tell(what)
    }

    companion object {
        private const val LIFTED = "false"
        private const val UNSET = ""
        private const val KILLED = 137
        private const val TELL_AGAIN_MS = 10 * 60_000L

        fun on(
            context: Context,
            tell: (what: String) -> Unit,
        ) = ChildLimit(ThisPhone(context), System::currentTimeMillis, tell)
    }

    private class ThisPhone(
        private val context: Context,
    ) : Phone {
        private val prefs = context.getSharedPreferences("child-limit", Context.MODE_PRIVATE)

        override val sdk = Build.VERSION.SDK_INT

        override var undoTo: String?
            get() = prefs.getString(UNDO_TO, null)
            set(value) = prefs.edit { putString(UNDO_TO, value) }

        override fun setting(): String? = runCatching { Settings.Global.getString(context.contentResolver, MONITOR) }.getOrNull()

        @SuppressLint("PrivateApi")
        override fun flag(): String? =
            runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, OVERRIDE + MONITOR) as? String }.getOrNull()?.takeIf(String::isNotEmpty)

        override fun mayWrite() = context.hasPermission(Manifest.permission.WRITE_SECURE_SETTINGS)

        override fun write(value: String?) {
            Settings.Global.putString(context.contentResolver, MONITOR, value)
        }

        private companion object {
            const val UNDO_TO = "undo-to"
            const val MONITOR = "settings_enable_monitor_phantom_procs"
            const val OVERRIDE = "persist.sys.fflag.override."
        }
    }
}
