package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhiScrubTest {
    private fun s(text: String) = PhiScrub.scrub(text).text

    @Test fun takesOutIdentifiers() {
        assertEquals("MRN [ID], DOB [DATE], call [PHONE]", s("MRN 4839201, DOB 3/14/1952, call (212) 555-0147"))
        assertEquals("[SSN] and [EMAIL]", s("123-45-6789 and jane.doe@example.com"))
        assertEquals("seen [DATE] and [DATE]", s("seen 2026-12-01 and Dec 3, 2026"))
        assertEquals("acct [ID]", s("acct A1234-77"))
        assertEquals("ref [ID]", s("ref 99812345"))
        assertEquals("lives at [ADDRESS] near the park", s("lives at 221 West End Ave near the park"))
    }

    @Test fun takesOutPatientNames() {
        assertEquals("Mr [NAME] in 12 has K 6.1", s("Mr. John Smith in 12 has K 6.1"))
        assertEquals("pt [NAME] needs HD tonight", s("pt Garcia needs HD tonight"))
        assertEquals("Patient [NAME] called", s("Patient: Maria Lopez called"))
        assertEquals("pt in room 4", s("pt in room 4"))
    }

    @Test fun leavesClinicalNumbersAlone() {
        for (t in listOf("K 6.1, Cr 2.4 from 1.1, BP 90/60, HR 112", "cisplatin 75 mg/m2 on day 1", "eGFR 38, UPCR 1.2 g/g", "Dr. Lee wants a renal US", "tacrolimus trough 12.4")) {
            assertEquals(t, s(t))
            assertEquals(0, PhiScrub.scrub(t).removed)
        }
    }

    @Test fun agesOver89AreGrouped() {
        assertEquals("a 90+ yo with AKI", s("a 93 yo with AKI"))
        assertEquals("a 67 yo with AKI", s("a 67 yo with AKI"))
    }

    @Test fun rawSkipsIt() {
        val r = PhiScrub.scrub("!raw MRN 4839201")
        assertEquals("MRN 4839201", r.text)
        assertEquals(0, r.removed)
        assertTrue(PhiScrub.scrub("MRN 4839201").removed > 0)
        assertFalse(s("summarize my day").contains("["))
    }
}
