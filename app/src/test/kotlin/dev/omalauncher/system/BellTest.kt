package dev.omalauncher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class BellTest {
    @Test fun ringsAreKeptAsTheyWereSet() {
        val rings = listOf(Bell.Ring(1, 1_800_000_000_000, "Timer: 5 minutes", true), Bell.Ring(2, 1_800_000_300_000, "Alarm for 7:00", false))
        assertEquals(rings, Bell.read(Bell.write(rings)))
        assertTrue(Bell.read(null).isEmpty())
        assertTrue(Bell.read("not json").isEmpty())
    }

    @Test fun anAlarmIsForTheNextTimeTheClockShowsIt() {
        val evening = ZonedDateTime.parse("2026-12-22T22:30:15-05:00[America/New_York]")
        assertEquals(ZonedDateTime.parse("2026-12-23T06:45:00-05:00[America/New_York]"), QuickPhone.next(LocalTime.of(6, 45), evening))
        assertEquals(ZonedDateTime.parse("2026-12-22T23:00:00-05:00[America/New_York]"), QuickPhone.next(LocalTime.of(23, 0), evening))
        assertEquals(ZonedDateTime.parse("2026-12-23T22:30:00-05:00[America/New_York]"), QuickPhone.next(LocalTime.of(22, 30), evening))
    }
}
