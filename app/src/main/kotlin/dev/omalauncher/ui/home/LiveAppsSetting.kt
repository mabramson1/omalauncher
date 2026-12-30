package dev.omalauncher.ui.home

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.page.LiveApps
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.voice.Developer
import dev.omalauncher.ui.voice.SettingUp

@Composable
internal fun LiveAppsSetting(runtime: Runtime) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val apps = runtime.liveApps() ?: remember(runtime) { runtime.makeLiveApps() } ?: return
    LiveAppsRows(apps)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiveAppsRows(apps: LiveApps) {
    val need = apps.need
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            !apps.wanted -> Note(R.string.live_page_off)
            apps.ready -> {
                Note(R.string.live_page_on, Palette.green)
                if (!apps.door.staysWithoutWiFi) {
                    Note(R.string.live_page_needs_usb, Palette.foreground)
                    Developer(LocalContext.current)
                }
            }
            need != null && apps.connecting -> SettingUp(apps.door, need)
            apps.connecting -> Note(R.string.live_page_starting, Palette.accent)
            else -> Note(R.string.live_page_waiting, Palette.foreground)
        }
        if (apps.wanted) apps.trouble?.let { BasicText(it, style = Mono.copy(color = Palette.red, fontSize = TextSize.Small)) }
        BracketAction(
            stringResource(
                when {
                    !apps.wanted -> R.string.live_page_turn_on
                    apps.ready || apps.connecting -> R.string.live_page_turn_off
                    else -> R.string.live_page_start_now
                },
            ),
            if (apps.wanted && (apps.ready || apps.connecting)) Palette.muted else Palette.accent,
            Modifier.offset(x = (-8).dp),
        ) { if (apps.wanted && (apps.ready || apps.connecting)) apps.turnOff() else apps.turnOn() }
    }
}

@Composable
private fun Note(
    text: Int,
    color: Color = Palette.muted,
) = BasicText(stringResource(text), style = Mono.copy(color = color, fontSize = TextSize.Small))
