package dev.omalauncher.ui.voice

import android.Manifest
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.system.declares
import dev.omalauncher.system.hasPermission
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.landsOn
import dev.omalauncher.SettingsPage

@Composable
internal fun LooksInto(
    host: Runtime,
    returns: Int,
) {
    val context = LocalContext.current
    val services = host.widgets.services
    val closed =
        remember(returns) {
            listOfNotNull(
                R.string.skydive_looks_calendar.takeIf { !context.hasPermission(Manifest.permission.READ_CALENDAR) },
                R.string.skydive_looks_notifications.takeIf { !services.media.granted },
                R.string.skydive_looks_texts.takeIf { context.declares(Manifest.permission.READ_SMS) && !services.grants.allows(Manifest.permission.READ_SMS) },
            )
        }
    Column {
        BasicText(stringResource(R.string.skydive_looks), Modifier.landsOn(stringResource(R.string.skydive_looks)).padding(top = 8.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicText(stringResource(R.string.skydive_looks_hint), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        if (closed.isEmpty()) return@Column
        BasicText(stringResource(R.string.skydive_looks_closed, closed.map { stringResource(it) }.joinToString(", ")), Modifier.padding(top = 4.dp), style = Mono.copy(color = Palette.named("yellow") ?: Palette.accent, fontSize = TextSize.Small))
        BracketAction(stringResource(R.string.skydive_looks_allow), Palette.accent, Modifier.offset(x = (-8).dp)) { host.openSettings(SettingsPage.Permissions) }
    }
}
