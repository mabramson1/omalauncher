package dev.omalauncher.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style

object PowerSaver {
    var on by mutableStateOf(false)
        private set

    var plugged by mutableStateOf(true)
        private set

    val spares: Boolean get() = spares(on, plugged, LauncherStyle.style[Style.ON_BATTERY])

    const val FRAME_RATE = 20.0

    fun start(context: Context) {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { plugged = it.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 }
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    plugged = intent.action == Intent.ACTION_POWER_CONNECTED
                }
            },
            IntentFilter(Intent.ACTION_POWER_CONNECTED).apply { addAction(Intent.ACTION_POWER_DISCONNECTED) },
        )
        val power = context.getSystemService(PowerManager::class.java) ?: return
        on = power.isPowerSaveMode
        context.registerNotExported(IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)) { on = power.isPowerSaveMode }
    }

    fun spares(
        saver: Boolean,
        plugged: Boolean,
        onBattery: String,
    ): Boolean = saver || (!plugged && onBattery == "less")

    fun frameRate(
        declared: Double,
        saver: Boolean = on,
    ) = if (saver) minOf(declared, FRAME_RATE) else declared

    fun pollMillis(
        kind: String,
        millis: Long,
        saver: Boolean = spares,
    ): Long {
        if (!saver) return millis
        val floor =
            when {
                kind == "http" -> 120_000L
                kind == "cmd" -> 15_000L
                kind.startsWith("android.") -> 10_000L
                else -> return millis
            }
        return maxOf(millis, floor)
    }

    fun nextPollMillis(
        kind: String,
        every: Long,
        lastWait: Long,
        saver: Boolean = spares,
    ) = if (lastWait < every) lastWait else pollMillis(kind, every, saver)
}
