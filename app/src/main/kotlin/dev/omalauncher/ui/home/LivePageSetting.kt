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
import dev.omalauncher.apps.AppHit
import dev.omalauncher.page.LivePage
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.voice.Developer
import dev.omalauncher.ui.voice.SettingUp

@Composable
internal fun LivePageSetting(runtime: Runtime) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    if (runtime.sideApp() !is AppHit.Android) return
    val page = runtime.livePage() ?: remember(runtime) { runtime.makeLivePage() } ?: return
    LivePageRows(page)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LivePageRows(page: LivePage) {
    val need = page.need
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            !page.wanted -> Note(R.string.live_page_off)
            page.ready -> {
                Note(R.string.live_page_on, Palette.green)
                if (!page.door.staysWithoutWiFi) {
                    Note(R.string.live_page_needs_usb, Palette.foreground)
                    Developer(LocalContext.current)
                }
            }
            need != null && page.connecting -> SettingUp(page.door, need)
            page.connecting -> Note(R.string.live_page_starting, Palette.accent)
            else -> Note(R.string.live_page_waiting, Palette.foreground)
        }
        if (page.wanted) page.trouble?.let { BasicText(it, style = Mono.copy(color = Palette.red, fontSize = TextSize.Small)) }
        BracketAction(
            stringResource(
                when {
                    !page.wanted -> R.string.live_page_turn_on
                    page.ready || page.connecting -> R.string.live_page_turn_off
                    else -> R.string.live_page_start_now
                },
            ),
            if (page.wanted && (page.ready || page.connecting)) Palette.muted else Palette.accent,
            Modifier.offset(x = (-8).dp),
        ) { if (page.wanted && (page.ready || page.connecting)) page.turnOff() else page.turnOn() }
    }
}

@Composable
private fun Note(
    text: Int,
    color: Color = Palette.muted,
) = BasicText(stringResource(text), style = Mono.copy(color = color, fontSize = TextSize.Small))
