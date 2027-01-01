package dev.omalauncher.widgets

import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.system.Happening
import dev.omalauncher.system.PowerSaver
import dev.omalauncher.system.Routines
import dev.omalauncher.theme.PresetSwitch
import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

enum class Moment(
    private val source: String,
    private val words: Regex,
) {
    Meeting("android.calendar", Regex("calendar|agenda|schedule|meeting")),
    Music("android.media", Regex("music|player|media|podcast|spotify|youtube\\.music|tidal|soundcloud")),
    LowBattery("android.battery", Regex("battery")),
    ;

    fun fits(
        item: HomeItem,
        playing: String? = null,
    ): Int =
        when (item) {
            is WidgetItem -> {
                val kinds = item.spec.program?.globals.orEmpty().filterIsInstance<Global.Source>().map { it.kind }.toSet()
                val named = words.containsMatchIn(item.spec.name.lowercase())
                (if (source in kinds) PART / kinds.size else 0) + if (named && (source in kinds || kinds.isEmpty())) NAMED else 0
            }
            is AppWidgetItem -> fits(item.provider.flattenToString(), playing)
            else -> 0
        }

    internal fun fits(
        provider: String,
        playing: String?,
    ): Int =
        when {
            this == Music && provider.substringBefore('/') == playing -> NAMED
            words.containsMatchIn(provider.lowercase()) -> PART
            else -> 0
        }

    private companion object {
        const val NAMED = 100
        const val PART = 60
    }
}

class SmartStacks(
    private val scope: CoroutineScope,
    private val stacks: Stacks,
    private val updates: (String) -> Flow<Value>?,
    private val playing: () -> String?,
) {
    private var calendar: Value? = null
    private var media: Value? = null
    private var battery: Value? = null

    fun start() {
        scope.launch {
            snapshotFlow { stacks.entries.any { it.smart } }.distinctUntilChanged().collectLatest { on ->
                if (!on) return@collectLatest stacks.happens(emptyList(), null)
                launch { updates("calendar")?.collect { calendar = it; look() } }
                launch { updates("media")?.collect { media = it; look() } }
                launch { updates("battery")?.collect { battery = it; look() } }
                launch { snapshotFlow { PowerSaver.plugged }.collect { look() } }
                while (true) {
                    delay(LOOK_MS)
                    look()
                }
            }
        }
    }

    private fun look() {
        val plays = ((media as? Obj)?.fields?.get("playing") as? Bool)?.v == true
        stacks.happens(moments(System.currentTimeMillis() / 1000, calendar?.let(Routines::happenings).orEmpty(), plays, battery?.let(PresetSwitch::percent)?.takeUnless { PowerSaver.plugged }), if (plays) playing() else null)
    }

    companion object {
        fun moments(
            now: Long,
            events: List<Happening>,
            plays: Boolean,
            level: Int?,
        ): List<Moment> {
            val ahead = events.filter { it.end - it.start < ALL_DAY }.map { it.start - now }
            return listOfNotNull(
                Moment.Meeting.takeIf { ahead.any { it in -BEGUN..SOON } },
                Moment.LowBattery.takeIf { level != null && level <= LOW },
                Moment.Music.takeIf { plays },
                Moment.Meeting.takeIf { ahead.any { it in SOON..LATER } },
            ).distinct()
        }

        private const val MINUTE = 60L
        private const val BEGUN = 5 * MINUTE
        private const val SOON = 15 * MINUTE
        private const val LATER = 60 * MINUTE
        private const val ALL_DAY = 20 * 60 * MINUTE
        private const val LOOK_MS = 30_000L
        private const val LOW = 20
    }
}
