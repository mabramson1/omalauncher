package dev.omalauncher.ui

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.system.Haptics

/**
 * Android lays out left to right without supportsRtl, which the manifest leaves off: a phone in a right-to-left
 * language the launcher has no text for shows English, left to right.
 */
@Composable
fun LauncherDirection(content: @Composable () -> Unit) {
    val view = LocalView.current
    val own = LocalHapticFeedback.current
    val haptics = remember(view, own) { own as? LauncherHaptics ?: LauncherHaptics(own, view) }
    CompositionLocalProvider(LocalLayoutDirection provides if (AppLanguage.rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalHapticFeedback provides haptics, content = content)
}

private class LauncherHaptics(
    private val own: HapticFeedback,
    private val view: View,
) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) =
        Haptics.perform(view, long = hapticFeedbackType == HapticFeedbackType.LongPress) { own.performHapticFeedback(hapticFeedbackType) }
}

@Composable
fun LeftToRight(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
