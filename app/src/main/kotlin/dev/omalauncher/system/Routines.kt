package dev.omalauncher.system

import android.app.NotificationManager
import android.content.Context
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.ui.home.HomeRule
import dev.omalauncher.ui.home.HomeSchedule
import dev.omalauncher.widgets.runtime.MediaListener
import dev.omalauncher.widgets.runtime.PhoneLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

class Routines(
    private val context: Context,
    private val style: StyleStore,
    private val location: PhoneLocation,
    private val scope: CoroutineScope,
) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("routines", Context.MODE_PRIVATE)
    private var job: Job? = null

    var hidden by mutableStateOf(emptySet<String>())
        private set

    var active by mutableStateOf(emptyList<HomeRule>())
        private set

    val dndAllowed get() = MediaListener.connected != null

    @MainThread
    fun start() {
        if (job != null) return
        job =
            scope.launch {
                while (true) {
                    tick()
                    delay(TICK_MS)
                }
            }
    }

    @MainThread
    fun tick() {
        val rules = HomeSchedule.parse(style.style[Style.HOME_SCHEDULE]).rules
        val place = if (rules.any { it.needsLocation }) location.lastPlace() else null
        val matching = rules.filter { it.matches(LocalDateTime.now(), place) }
        active = matching
        hidden = matching.flatMapTo(HashSet()) { it.hide }
        quiet(matching.any { it.dnd })
    }

    private fun quiet(wanted: Boolean) {
        val listener = MediaListener.connected ?: return
        val ours = prefs.getBoolean(DND_OURS, false)
        val filter = notifications.currentInterruptionFilter
        runCatching {
            when {
                wanted && filter == NotificationManager.INTERRUPTION_FILTER_ALL -> {
                    listener.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)
                    prefs.edit { putBoolean(DND_OURS, true) }
                }
                !wanted && ours -> {
                    if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) listener.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_ALL)
                    prefs.edit { putBoolean(DND_OURS, false) }
                }
            }
        }.onFailure { Log.w("routines", "couldn't change Do Not Disturb", it) }
    }

    private companion object {
        const val TICK_MS = 60_000L
        const val DND_OURS = "dnd_ours"
    }
}
