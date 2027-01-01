package dev.omalauncher.ui

import android.app.Activity
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import dev.omalauncher.system.PowerSaver
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style

@Composable
internal fun FrameRateEffect(activity: Activity) {
    val rate = rateFor(LauncherStyle.style[Style.FRAME_RATE], saver = PowerSaver.on || PowerSaver.hot)
    LaunchedEffect(rate) { activity.window.runsAt(rate) }
}

private fun Window.runsAt(rate: Rate) {
    @Suppress("DEPRECATION")
    val display = windowManager.defaultDisplay
    val mode = modeFor(rate, display.supportedModes.map { Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }, display.mode.modeId)
    if (attributes.preferredDisplayModeId != mode) attributes = attributes.apply { preferredDisplayModeId = mode }
}

internal class LauncherMotion private constructor(
    context: Context,
) : MotionDurationScale {
    private val resolver = context.contentResolver

    private var system by mutableFloatStateOf(read())

    override val scaleFactor get() = motionScale(system, LauncherStyle.style[Style.ANIMATION_SPEED])

    private fun read() = runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)

    companion object {
        @OptIn(InternalComposeUiApi::class)
        fun start(context: Context) {
            val motion = LauncherMotion(context)
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        motion.system = motion.read()
                    }
                },
            )
            WindowRecomposerPolicy.setFactory { root -> root.createLifecycleAwareWindowRecomposer(motion) }
        }
    }
}
