package dev.omalauncher.skydive

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LookUpTest {
    private val zone = ZoneId.of("America/New_York")

    private fun at(
        day: Int,
        hour: Int,
        minute: Int = 0,
    ) = LocalDateTime.of(2027, 1, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private var calendar: List<LookUp.Found>? =
        listOf(
            LookUp.Found(at(1, 13), "Lunch with Dana", "Casa Enrique"),
            LookUp.Found(at(3, 11), "Check-out Hyatt Centric", "Key Largo. Late checkout asked for"),
            LookUp.Found(at(4, 9), "Clinic", ""),
        )
    private var notifications: List<LookUp.Found>? = listOf(LookUp.Found(at(1, 8), "Gmail: Hyatt", "Your stay starts tomorrow"), LookUp.Found(at(1, 7), "Slack: Sam", "the checks came back"))
    private var texts: List<LookUp.Found>? = null

    private fun look(words: String) =
        runBlocking {
            LookUp(
                listOf(LookUp.Source("calendar") { calendar }, LookUp.Source("notifications") { notifications }, LookUp.Source("text messages") { texts }),
                now = { at(1, 10, 40) },
                zone = zone,
            ).look(words)
        }

    @Test fun itFindsAWordHoweverItsWritten() {
        for (words in listOf("checkout", "check out", "check-out hotel", "CHECKOUT")) {
            val said = look(words)
            assertTrue("$words: $said", "calendar, Sun Jan 3 11:00: Check-out Hyatt Centric; Key Largo. Late checkout asked for" in said)
        }
    }

    @Test fun notesAndPastEventsAreSearchedToo() {
        calendar =
            listOf(
                LookUp.Found(at(1, 9) - 40 * 86_400_000L, "Dentist", "Astoria"),
                LookUp.Found(at(5, 15), "Tumor board", "Annenberg 23", notes = "Join at the link. " + "The agenda comes later. ".repeat(12) + "Passcode for the room is 4471. Bring the slides."),
            )
        assertTrue(look("dentist"), "Sun Nov 22 09:00: Dentist; Astoria" in look("dentist"))
        val said = look("passcode tumor board")
        assertTrue(said, "Tumor board; Annenberg 23; notes: …" in said && "Passcode for the room is 4471" in said)
        assertFalse("notes without the words stay out", "agenda" in look("annenberg"))
        assertFalse("what's over isn't next", "Dentist" in look("tumor").substringAfter("Next in the calendar"))
    }

    @Test fun whatHasMoreOfTheWordsComesFirst() {
        val said = look("hyatt checkout stay")
        assertTrue(said, said.indexOf("Check-out Hyatt") < said.indexOf("Your stay starts"))
        assertFalse(said, "the checks came back" in said)
    }

    @Test fun itSaysWhatTimeItIsAndWhatComesNext() {
        val said = look("dentist")
        assertTrue(said, said.startsWith("Now it's Fri Jan 1 2027 10:40."))
        assertTrue(said, "Nothing there has any of these words" in said)
        assertTrue("the next ones help with a question like what's next", "Next in the calendar: Fri Jan 1 13:00 Lunch with Dana" in said)
    }

    @Test fun itSaysWhereItMayNotLook() {
        assertTrue("text messages" in look("hyatt").substringAfter("may not read: "))
        calendar = null
        val said = look("hyatt")
        assertTrue(said, "may not read: calendar, text messages" in said)
    }

    @Test fun smallWordsFindNothing() {
        assertTrue("Nothing there has" in look("when is my the with"))
    }

    @Test fun onlyAFewShortLinesLeaveThePhone() {
        notifications = List(200) { LookUp.Found(at(1, 9), "Gmail: Hyatt $it", "offer ".repeat(200)) }
        assertTrue(look("hyatt").length < 3_500)
    }
}
