package dev.omalauncher.ui.home

import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.hidden.HiddenDoor
import dev.omalauncher.page.LiveApps
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.store.Chip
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
                Connection(apps)
            }
            need != null && apps.connecting -> SettingUp(apps.door, need)
            apps.connecting -> Note(R.string.live_page_starting, Palette.accent)
            else -> {
                Note(R.string.live_page_waiting, Palette.foreground)
                Connection(apps)
            }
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

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Connection(apps: LiveApps) {
    val usb = switchedOn(HiddenDoor.USB)
    val wireless = switchedOn(HiddenDoor.WIRELESS)
    val stays = apps.keeps == LiveApps.Keeps.Always
    Note(R.string.live_keep, Palette.foreground)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(stringResource(R.string.live_keep_always), stays) { apps.keep(LiveApps.Keeps.Always) }
        Chip(stringResource(R.string.live_keep_home), !stays) { apps.keep(LiveApps.Keeps.OnHome) }
    }
    Note(
        when {
            !stays -> R.string.live_keep_home_how
            !usb -> R.string.live_page_needs_usb
            wireless -> R.string.live_keep_both
            else -> R.string.live_keep_usb
        },
    )
    if (!stays && usb) Note(R.string.live_keep_usb_still)
    if (stays && usb && wireless && apps.door.turnsItself) {
        BracketAction(stringResource(R.string.live_keep_wireless_off), Palette.accent, Modifier.offset(x = (-8).dp), onClick = apps::wirelessOff)
    } else if (stays != usb) {
        Developer(LocalContext.current)
    }
}

@Composable
private fun switchedOn(setting: String): Boolean {
    val resolver = LocalContext.current.contentResolver
    var on by remember { mutableStateOf(Settings.Global.getInt(resolver, setting, 0) == 1) }
    DisposableEffect(resolver, setting) {
        val watch =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    on = Settings.Global.getInt(resolver, setting, 0) == 1
                }
            }
        resolver.registerContentObserver(Settings.Global.getUriFor(setting), false, watch)
        onDispose { resolver.unregisterContentObserver(watch) }
    }
    return on
}

@Composable
private fun Note(
    text: Int,
    color: Color = Palette.muted,
) = BasicText(stringResource(text), style = Mono.copy(color = color, fontSize = TextSize.Small))
