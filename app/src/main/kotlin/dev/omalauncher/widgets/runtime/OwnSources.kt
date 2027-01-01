package dev.omalauncher.widgets.runtime

import dev.omalauncher.skydive.LookUp
import dev.omalauncher.skydive.LookUp.Found
import dev.omalauncher.skydive.LookUp.Source
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun ownSources(
    calendar: PhoneCalendar,
    notifications: Notifications,
    sms: PhoneSms,
): List<Source> =
    listOf(
        Source(LookUp.CALENDAR) { withContext(Dispatchers.Main) { calendar.search(DAYS_BACK, DAYS_AHEAD, MOST_EVENTS) }?.map(::eventFound) },
        Source("notifications") { withContext(Dispatchers.IO) { notifications.value() }.let(::notificationsFound) },
        Source("text messages") { withContext(Dispatchers.IO) { sms.texts(MOST_TEXTS) }?.map(::textFound) },
    )

internal fun eventFound(event: Value): Found =
    Found(event.time("start"), event.text("title"), event.text("location"), plain(event.text("notes")), event.time("end"), allDay = event.field("allDay")?.truthy == true)

internal fun notificationsFound(all: Value): List<Found>? {
    if (all.field("available")?.truthy != true) return null
    return all.list("items").map { n ->
        val messages = n.list("messages").map { m -> listOf(m.text("sender"), m.text("text")).filter { it.isNotEmpty() }.joinToString(": ") }
        Found(n.time("time"), listOf(n.text("app"), n.text("title")).filter { it.isNotEmpty() }.joinToString(": "), messages.ifEmpty { listOf(n.text("text")) }.joinToString(" / "))
    }
}

internal fun textFound(text: Value): Found {
    val who = text.text("name").ifEmpty { text.text("address") }
    return Found(text.time("time"), if (text.field("outgoing")?.truthy == true) "the user to $who" else "from $who", text.text("text"))
}

private fun plain(html: String): String = html.replace(MARKUP, " ").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").replace(SPACE, " ").trim()

private val MARKUP = Regex("</?[a-zA-Z][^>]*>")
private val SPACE = Regex("\\s+")

private fun Value.field(name: String): Value? = (this as? Obj)?.fields?.get(name)

private fun Value.text(name: String): String = field(name)?.takeIf { it.truthy }?.toString().orEmpty()

private fun Value.list(name: String): List<Value> = (field(name) as? Lst)?.items.orEmpty()

private fun Value.time(name: String): Long = ((field(name) as? Num)?.v ?: 0.0).times(1000).toLong()

private const val DAYS_BACK = 400
private const val DAYS_AHEAD = 400
private const val MOST_EVENTS = 800
private const val MOST_TEXTS = 1_500
