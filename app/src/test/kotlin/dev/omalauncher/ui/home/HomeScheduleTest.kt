package dev.omalauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class HomeScheduleTest {
    private val rules =
        HomeSchedule.parse(
            listOf(
                "near 40.7900,-73.9526 400m page 3",
                "mon-fri 08:00-17:30 page 2",
                "sat,sun 22:00-07:00 page 4",
            ),
        ).rules

    private val wednesdayNoon = LocalDateTime.of(2026, 12, 9, 12, 0)

    @Test fun theFirstRuleThatMatchesWins() {
        assertEquals(3, HomeSchedule.page(rules, wednesdayNoon, 40.7905 to -73.9530))
        assertEquals(2, HomeSchedule.page(rules, wednesdayNoon, 40.7400 to -73.9500))
        assertEquals(2, HomeSchedule.page(rules, wednesdayNoon, null))
        assertNull(HomeSchedule.page(rules, LocalDateTime.of(2026, 12, 9, 18, 0), null))
    }

    @Test fun aTimeRangeCanCrossMidnight() {
        assertEquals(4, HomeSchedule.page(rules, LocalDateTime.of(2026, 12, 12, 23, 30), null))
        assertEquals(4, HomeSchedule.page(rules, LocalDateTime.of(2026, 12, 13, 6, 59), null))
        assertNull(HomeSchedule.page(rules, LocalDateTime.of(2026, 12, 13, 7, 0), null))
    }

    @Test fun dayRangesWrapAroundTheWeek() {
        val weekend = HomeSchedule.parse(listOf("fri-mon page 5")).rules
        assertEquals(5, HomeSchedule.page(weekend, LocalDateTime.of(2026, 12, 14, 9, 0), null))
        assertNull(HomeSchedule.page(weekend, wednesdayNoon, null))
    }

    @Test fun aRuleCanQuietThePhoneAndHideApps() {
        val clinic = HomeSchedule.parse(listOf("weekdays 08:00-17:30 dnd hide com.instagram.android,com.reddit.frontpage", "daily page 1")).rules
        val now = clinic.filter { it.matches(wednesdayNoon, null) }
        assertEquals(2, now.size)
        assertTrue(now[0].dnd)
        assertEquals(setOf("com.instagram.android", "com.reddit.frontpage"), now[0].hide)
        assertEquals("a rule without a page leaves the page to the next", 1, HomeSchedule.page(clinic, wednesdayNoon, null))
        assertNotNull(HomeSchedule.problem("weekdays hide"))
    }

    @Test fun saysWhatItCouldntRead() {
        assertNull(HomeSchedule.problem("daily 07:00-09:00 page 1"))
        assertNull(HomeSchedule.problem("weekdays near 40.79,-73.95 2km page 2"))
        for (bad in listOf("mon-fri 08:00-17:30", "funday page 2", "mon 25:00-26:00 page 1", "near 40.79 page 2", "near 40.79,-73.95 page 2", "page two")) {
            assertNotNull(bad, HomeSchedule.problem(bad))
        }
        assertTrue(HomeSchedule.metresBetween(40.7900, -73.9526, 40.7900, -73.9526) < 1)
        assertEquals(111_195.0, HomeSchedule.metresBetween(0.0, 0.0, 1.0, 0.0), 50.0)
    }

    @Test fun rulesFollowWhatThePhoneIsDoing() {
        val rules =
            HomeSchedule.parse(
                listOf(
                    "during amion page 3 hide com.instagram.android",
                    "bluetooth \"Matt's car\" do app:com.google.android.apps.maps",
                    "weekdays charging dnd",
                    "notified STAT do ask: what does this page need from me?",
                ),
            ).rules
        assertEquals(4, rules.size)
        val noon = wednesdayNoon.atZone(java.time.ZoneId.systemDefault()).toEpochSecond()
        val onCall = Situation(wednesdayNoon, null, events = listOf(Happening("Renal Consult", "Amion msrenal import", noon - 3600, noon + 3600)))
        assertEquals(3, HomeSchedule.page(rules, onCall))
        assertNull(HomeSchedule.page(rules, onCall.copy(events = listOf(Happening("Renal Consult", "Amion msrenal import", noon + 60, noon + 3600)))))
        assertTrue(rules[1].matches(Situation(wednesdayNoon, null, bluetooth = listOf("Matt's car audio"))))
        assertEquals("app:com.google.android.apps.maps", rules[1].then)
        assertTrue(rules[2].matches(Situation(wednesdayNoon, null, charging = true)))
        assertTrue(!rules[2].matches(Situation(wednesdayNoon, null, charging = false)))
        val stat = rules[3]
        assertTrue("a moment never holds", !stat.matches(onCall))
        assertTrue(stat.hears(Heard("TigerConnect", "com.tigertext", "STAT page", "bed 12"), onCall))
        assertTrue(!stat.hears(Heard("Gmail", "com.google.android.gm", "newsletter", "hi"), onCall))
        assertEquals("ask: what does this page need from me?", stat.then)
    }

    @Test fun saysWhatAnEventRuleIsMissing() {
        assertNull(HomeSchedule.problem("during clinic do notify: clinic started"))
        assertNotNull(HomeSchedule.problem("notified STAT page 2"))
        assertNotNull(HomeSchedule.problem("notified STAT"))
        assertNotNull(HomeSchedule.problem("during"))
        assertNotNull(HomeSchedule.problem("charging do launch-rockets"))
        assertNotNull(HomeSchedule.problem("charging do sh:"))
    }
}
