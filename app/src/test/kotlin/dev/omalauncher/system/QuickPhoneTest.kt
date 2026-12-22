package dev.omalauncher.system

import dev.omalauncher.voice.Quick.Agenda.Day
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QuickPhoneTest {
    private val now = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, ZoneId.of("America/New_York"))

    private fun event(
        title: String,
        fromHour: Long,
        hours: Long = 1,
        allDay: Boolean = false,
    ): QuickPhone.Event {
        val start = now.toLocalDate().atStartOfDay(now.zone).plusHours(fromHour).toEpochSecond().toDouble()
        return QuickPhone.Event(title, start, start + hours * 3600, allDay, "")
    }

    private val all = listOf(event("Rounds", 7, 3), event("Holiday", 0, 24, allDay = true), event("Early", 6), event("Clinic", 13), event("Call", 11), event("Dinner", 24 + 18))

    private fun picked(day: Day) = QuickPhone.pick(all, day, now).map { it.title }

    @Test fun nextIsWhatHasntStartedYet() = assertEquals(listOf("Call", "Clinic", "Dinner"), picked(Day.Next))

    @Test fun todayLeavesOutWhatIsOver() = assertEquals(listOf("Holiday", "Rounds", "Call", "Clinic"), picked(Day.Today))

    @Test fun tomorrowIsOnlyTomorrow() = assertEquals(listOf("Dinner"), picked(Day.Tomorrow))

    @Test fun aNameIsMatchedByItsWords() {
        assertTrue(QuickPhone.heardAs("dana", "Dana Levi"))
        assertTrue(QuickPhone.heardAs("Dana Levi", "Levi, Dana"))
        assertFalse(QuickPhone.heardAs("dan", "Dana Levi"))
        assertFalse(QuickPhone.heardAs("dana", ""))
    }
}
