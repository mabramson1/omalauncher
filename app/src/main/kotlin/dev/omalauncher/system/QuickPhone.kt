package dev.omalauncher.system

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.provider.AlarmClock
import android.text.format.DateFormat
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import dev.omalauncher.apps.AndroidApp
import dev.omalauncher.apps.AndroidAppCatalog
import dev.omalauncher.apps.AppUsage
import dev.omalauncher.skydive.Instant
import dev.omalauncher.voice.Quick
import dev.omalauncher.widgets.WidgetServices
import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.runtime.PhoneCalendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant as Moment
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale

class QuickPhone(
    private val context: Context,
    private val services: () -> WidgetServices,
    private val apps: () -> AndroidAppCatalog,
    private val usage: AppUsage,
    private val calendar: PhoneCalendar,
    private val bell: () -> Bell,
    private val lowEnergy: (Boolean) -> Unit,
    private val scroll: suspend (String) -> Boolean,
) {
    suspend fun does(
        q: Quick,
        locked: Boolean = false,
    ): Quick.Done? =
        when (q) {
            is Quick.Torch -> torch(q.on)
            is Quick.Volume -> volume(q.to)
            is Quick.Media -> media(q.word)
            is Quick.Timer -> timer(q.seconds, locked)
            is Quick.Alarm -> alarm(q.at, locked)
            is Quick.Quiet -> quiet(q.on)
            is Quick.LowEnergy -> lowEnergy(q.on).let { Quick.Done(str(if (q.on) R.string.quick_low_energy_on else R.string.quick_low_energy_off)) }
            is Quick.Open -> open(q.name)
            is Quick.Go -> go(q.place)
            is Quick.Scroll -> if ((1..q.times).all { scroll(q.way) }) Quick.Done(str(R.string.quick_scroll, q.way)) else null
            is Quick.Agenda -> agenda(q.day)
            is Quick.Texts -> texts(q.from)
            is Quick.Fact -> fact(q)
        }

    private fun torch(on: Boolean): Quick.Done? {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) return null
        services().act("torch", listOf(bool(on))) {}
        return Quick.Done(str(if (on) R.string.quick_torch_on else R.string.quick_torch_off))
    }

    private fun volume(to: String): Quick.Done {
        val volume = services().volume
        val level = to.toDoubleOrNull()
        if (level != null) volume.control(Num(level)) else repeat(if (to == "up" || to == "down") STEPS else 1) { volume.control(Str(to)) }
        val now = ((volume.value() as? Obj)?.fields?.get("level") as? Num)?.v?.toInt() ?: 0
        return Quick.Done(str(if (to == "mute") R.string.quick_muted else R.string.quick_volume, now))
    }

    private fun playing(): Obj? = services().media.takeIf { it.granted }?.value()?.let { it as? Obj }?.takeIf { it.text("title").isNotEmpty() || it.text("app").isNotEmpty() }

    private fun media(word: String): Quick.Done? {
        playing() ?: return null
        services().media.control(word)
        return Quick.Done(
            str(
                when (word) {
                    "pause" -> R.string.quick_paused
                    "play" -> R.string.quick_playing
                    "next" -> R.string.quick_next_song
                    else -> R.string.quick_last_song
                },
            ),
        )
    }

    private fun timer(
        seconds: Int,
        locked: Boolean,
    ): Quick.Done? {
        val done = str(R.string.quick_timer, length(seconds)).let { Quick.Done(it, it) }
        if (locked) return done.takeIf { bell().set(System.currentTimeMillis() + seconds * 1_000L, done.note, counts = true) }
        val set = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return done.takeIf { start(set) }
    }

    private fun alarm(
        at: LocalTime,
        locked: Boolean,
    ): Quick.Done? {
        val done = str(R.string.quick_alarm, clock(at)).let { Quick.Done(it, it) }
        if (locked) return done.takeIf { bell().set(next(at, ZonedDateTime.now()).toInstant().toEpochMilli(), done.note, counts = false) }
        val set = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, at.hour).putExtra(AlarmClock.EXTRA_MINUTES, at.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return done.takeIf { start(set) }
    }

    private fun start(intent: Intent): Boolean {
        if (intent.resolveActivity(context.packageManager) == null) return false
        return runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    private fun quiet(on: Boolean): Quick.Done? {
        if (!services().media.granted) return null
        services().act("dnd", listOf(bool(on))) {}
        return Quick.Done(str(if (on) R.string.quick_dnd_on else R.string.quick_dnd_off))
    }

    private fun open(name: String): Quick.Done? {
        val all = apps().apps.toList()
        val label = Instant.app(name, all.map { it.label }) ?: named(name, all) ?: return null
        val app = all.filter { it.label == label }.sortedWith(compareBy<AndroidApp> { it.profile != null }.thenByDescending { usage.score("a:" + it.key) }).first()
        usage.record("a:" + app.key)
        apps().open(app)
        return Quick.Done(str(R.string.quick_opened, app.label))
    }

    private fun named(
        name: String,
        all: List<AndroidApp>,
    ): String? = all.filter { Instant.same(it.label, name) }.maxByOrNull { usage.score("a:" + it.key) }?.label

    private fun go(place: String): Quick.Done? {
        val done =
            when (place) {
                "lock" -> ScreenAgent.lock()
                "back" -> ScreenAgent.perform(AccessibilityService.GLOBAL_ACTION_BACK)
                "home" -> ScreenAgent.perform(AccessibilityService.GLOBAL_ACTION_HOME)
                "recents" -> ScreenAgent.perform(AccessibilityService.GLOBAL_ACTION_RECENTS)
                else -> SystemShade.forAction(place)?.open(context, ScreenAgent::perform) == true
            }
        return if (done) Quick.Done(place.replace('-', ' ')) else null
    }

    private suspend fun agenda(day: Quick.Agenda.Day): Quick.Done? {
        val all = calendar.read(DAYS, MOST_EVENTS) ?: return null
        val now = ZonedDateTime.now()
        val picked = pick(all.mapNotNull(::event), day, now)
        if (day == Quick.Agenda.Day.Next) {
            val next = picked.firstOrNull() ?: return aloud(str(R.string.quick_nothing_next))
            val at = Moment.ofEpochSecond(next.start.toLong()).atZone(now.zone)
            val away = ((next.start - now.toEpochSecond()) / 60).toInt()
            val whenIs =
                when {
                    away in 0..SOON_MINUTES -> str(R.string.quick_in, clock(at.toLocalTime()), length((away.coerceAtLeast(1)) * 60))
                    at.toLocalDate() == now.toLocalDate() -> str(R.string.quick_at, clock(at.toLocalTime()))
                    at.toLocalDate() == now.toLocalDate().plusDays(1) -> str(R.string.quick_tomorrow_at, clock(at.toLocalTime()))
                    else -> str(R.string.quick_day_at, weekday(at.toLocalDate()), clock(at.toLocalTime()))
                }
            return aloud(str(R.string.quick_next, next.title, whenIs) + if (next.location.isEmpty()) "" else " " + str(R.string.quick_place, next.location.lineSequence().first().take(PLACE)))
        }
        val which = str(if (day == Quick.Agenda.Day.Today) R.string.quick_today else R.string.quick_tomorrow)
        if (picked.isEmpty()) return aloud(str(R.string.quick_nothing_on, which))
        val told = picked.take(TOLD).joinToString(", ") { e -> if (e.allDay) str(R.string.quick_all_day, e.title) else str(R.string.quick_event, clock(Moment.ofEpochSecond(e.start.toLong()).atZone(now.zone).toLocalTime()), e.title) }
        val more = if (picked.size > TOLD) " " + str(R.string.quick_and_more, picked.size - TOLD) else ""
        return aloud(str(R.string.quick_events, which, told) + more)
    }

    private suspend fun texts(from: String?): Quick.Done? {
        val all = withContext(Dispatchers.IO) { services().sms.texts(LOOKED) }?.map { it as Obj }?.filter { it.fields["outgoing"] != bool(true) } ?: return null
        if (from != null) {
            val theirs = all.filter { m -> heardAs(from, m.text("name")) }.take(1).ifEmpty { return aloud(str(R.string.quick_no_texts_from, from)) }
            return aloud(theirs.joinToString(" ", transform = ::told))
        }
        val unread = all.filter { it.fields["read"] == bool(false) }
        if (unread.isEmpty()) return aloud(str(R.string.quick_no_texts) + (all.firstOrNull()?.let { " " + str(R.string.quick_last_text, told(it)) } ?: ""))
        val more = if (unread.size > TOLD_TEXTS) " " + str(R.string.quick_and_more, unread.size - TOLD_TEXTS) else ""
        return aloud(unread.take(TOLD_TEXTS).joinToString(" ", transform = ::told) + more)
    }

    private fun told(m: Obj): String = str(R.string.quick_text, m.text("name").ifEmpty { m.text("address") }, ago(m.number("time")), m.text("text").take(TEXT))

    private suspend fun fact(f: Quick.Fact): Quick.Done? =
        when (f) {
            Quick.Fact.Time -> aloud(str(R.string.quick_time, clock(LocalTime.now())))
            Quick.Fact.Date -> aloud(str(R.string.quick_date, DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), Date()).toString()))
            Quick.Fact.Battery -> {
                val b = dev.omalauncher.widgets.runtime.battery(context) as Obj
                aloud(str(if (b.fields["charging"] == bool(true)) R.string.quick_battery_charging else R.string.quick_battery, b.number("level").toInt()))
            }
            Quick.Fact.Playing -> playing()?.takeIf { it.text("title").isNotEmpty() }?.let { m -> aloud(if (m.text("artist").isEmpty()) m.text("title") else str(R.string.quick_song, m.text("title"), m.text("artist"))) }
            Quick.Fact.Calls -> {
                val since = System.currentTimeMillis() / 1000.0 - DAY_S
                val missed = withContext(Dispatchers.IO) { services().calls.history(LOOKED) }?.map { it as Obj }?.filter { it.text("direction") == "missed" && it.number("start") >= since }
                when {
                    missed == null -> null
                    missed.isEmpty() -> aloud(str(R.string.quick_no_missed))
                    else -> aloud(str(R.string.quick_missed, missed.distinctBy { it.text("name").ifEmpty { it.text("number") } }.take(TOLD).joinToString(", ") { str(R.string.quick_caller, it.text("name").ifEmpty { it.text("number") }, ago(it.number("start"))) }))
                }
            }
        }

    private fun aloud(text: String) = Quick.Done(text, text)

    private fun ago(at: Double): String {
        val minutes = ((System.currentTimeMillis() / 1000 - at) / 60).toInt()
        if (minutes < SOON_MINUTES) return str(R.string.quick_ago, length(minutes.coerceAtLeast(1) * 60))
        val then = Moment.ofEpochSecond(at.toLong()).atZone(ZoneId.systemDefault())
        val time = clock(then.toLocalTime())
        return if (then.toLocalDate() == LocalDate.now()) str(R.string.quick_at, time) else str(R.string.quick_day_at, weekday(then.toLocalDate()), time)
    }

    private fun weekday(day: LocalDate) = day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, locale)

    private val locale: Locale get() = context.resources.configuration.locales[0]

    private fun clock(at: LocalTime): String = DateFormat.getTimeFormat(context).format(Date.from(at.atDate(LocalDate.now()).atZone(ZoneId.systemDefault()).toInstant()))

    private fun length(seconds: Int): String {
        val parts = listOf(seconds / 3_600 to MeasureUnit.HOUR, seconds % 3_600 / 60 to MeasureUnit.MINUTE, seconds % 60 to MeasureUnit.SECOND).filter { it.first > 0 }.map { Measure(it.first, it.second) }
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE).formatMeasures(*parts.toTypedArray())
    }

    private fun str(
        id: Int,
        vararg args: Any,
    ) = context.getString(id, *args)

    internal data class Event(
        val title: String,
        val start: Double,
        val end: Double,
        val allDay: Boolean,
        val location: String,
    )

    companion object {
        private const val STEPS = 2
        private const val DAYS = 7
        private const val MOST_EVENTS = 100
        private const val TOLD = 5
        private const val TOLD_TEXTS = 3
        private const val LOOKED = 200
        private const val TEXT = 300
        private const val PLACE = 60
        private const val SOON_MINUTES = 90
        private const val DAY_S = 24 * 3_600

        private fun event(v: Value): Event? = (v as? Obj)?.let { Event(it.text("title"), it.number("start"), it.number("end"), (it.fields["allDay"] as? Bool)?.v == true, it.text("location")) }

        private fun Obj.text(key: String) = (fields[key] as? Str)?.v.orEmpty()

        private fun Obj.number(key: String) = (fields[key] as? Num)?.v ?: 0.0

        internal fun next(
            at: LocalTime,
            now: ZonedDateTime,
        ): ZonedDateTime = now.with(at).let { if (it.isAfter(now)) it else now.plusDays(1).with(at) }

        internal fun heardAs(
            said: String,
            name: String,
        ): Boolean {
            val words = Instant.plain(name).split(' ')
            val want = Instant.plain(said).split(' ').filter { it != "my" }
            return want.isNotEmpty() && want.all { it in words }
        }

        internal fun pick(
            all: List<Event>,
            day: Quick.Agenda.Day,
            now: ZonedDateTime,
        ): List<Event> {
            val seconds = now.toEpochSecond().toDouble()
            if (day == Quick.Agenda.Day.Next) return all.filter { !it.allDay && it.start >= seconds - JUST_STARTED_S }.sortedBy { it.start }
            val date = now.toLocalDate().plusDays(if (day == Quick.Agenda.Day.Tomorrow) 1 else 0)
            val from = date.atStartOfDay(now.zone).toEpochSecond().toDouble()
            val to = date.plusDays(1).atStartOfDay(now.zone).toEpochSecond().toDouble()
            return all.filter { it.start < to && it.end > maxOf(from, if (day == Quick.Agenda.Day.Today) seconds else from) }.sortedWith(compareBy({ !it.allDay }, { it.start }))
        }

        private const val JUST_STARTED_S = 300
    }
}
