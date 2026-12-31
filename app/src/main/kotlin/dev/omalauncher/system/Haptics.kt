package dev.omalauncher.system

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Style

internal object Haptics {
    fun perform(
        view: View,
        constant: Int,
    ) = perform(view, long = constant == HapticFeedbackConstants.LONG_PRESS) { view.performHapticFeedback(constant) }

    fun perform(
        view: View,
        long: Boolean,
        usual: () -> Unit,
    ) {
        when (LauncherStyle.style[Style.HAPTICS]) {
            "off" -> {}
            "light" -> view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            "strong" -> strong(view.context, long)
            else -> usual()
        }
    }

    private fun strong(
        context: Context,
        long: Boolean,
    ) {
        val effect = VibrationEffect.createPredefined(if (long) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_CLICK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java).vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        }
    }
}
