package dev.omalauncher.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScrubTest {
    @Test fun readsTheListOutOfAReply() {
        assertEquals(listOf("Ana Ruiz", "Hoboken"), LocalScrub.parse("""Here: ["Ana Ruiz", "Hoboken"]"""))
        assertEquals(emptyList<String>(), LocalScrub.parse("[]"))
        assertEquals(listOf("x1"), LocalScrub.parse("""["x1", 4, null]"""))
        assertNull(LocalScrub.parse("there are no names"))
        assertNull(LocalScrub.parse("[not json"))
    }

    @Test fun replacesOnlyWhatIsInTheText() {
        val (out, n) = LocalScrub.apply("Ana Ruiz from Hoboken has AKI, Cr 2.4", listOf("Ana Ruiz", "Hoboken", "Paris"))
        assertEquals("[PHI] from [PHI] has AKI, Cr 2.4", out)
        assertEquals(2, n)
    }

    @Test fun matchesWholeWordsLongestFirst() {
        assertEquals("[PHI] saw Annabel", LocalScrub.apply("Ana Ruiz saw Annabel", listOf("Ana", "Ana Ruiz")).first)
        assertEquals("[PHI] and [PHI] again", LocalScrub.apply("Ruiz and Ruiz again", listOf("Ruiz")).first)
    }

    @Test fun ignoresPlaceholdersAndJunk() {
        val text = "pt [NAME] on [DATE], seen by a"
        assertEquals(text to 0, LocalScrub.apply(text, listOf("[NAME]", "[DATE]", "a", " ", "...", "x".repeat(200))))
    }

    @Test fun keepsClinicalDetailsASmallModelListedAnyway() {
        val text = "Summarize for sign-out: Maria Gonzalez in bed 14, lives in Astoria, daughter Lucia calls from 917-555-0199. Cr 2.4 from 1.1 after cisplatin, on IV fluids."
        val lfm3 = listOf("Maria Gonzalez", "bed 14", "Astoria", "Lucia", "917-555-0199", "Cr 2.4 from 1.1", "cisplatin", "IV fluids")
        assertEquals(
            "Summarize for sign-out: [PHI] in bed 14, lives in [PHI], daughter [PHI] calls from [PHI]. Cr 2.4 from 1.1 after cisplatin, on IV fluids." to 4,
            LocalScrub.apply(text, lfm3),
        )
    }

    @Test fun tellsIdentifiersFromClinicalWords() {
        for (yes in listOf("Maria de la Cruz", "O'Brien", "Mary-Jane", "jo@example.com", "MRN 00412345", "212 555 0147")) assertTrue(yes, LocalScrub.identifying(yes))
        for (no in listOf("AKI", "CKD stage 3", "eGFR 38", "K 6.1", "cisplatin", "IV fluids", "de la", "bed 14", "12.345.678")) assertFalse(no, LocalScrub.identifying(no))
    }

    @Test fun asksWithTheTextAsTheUserMessage() {
        val m = LocalScrub.messages("hello")
        assertEquals("system", m.getJSONObject(0).getString("role"))
        assertEquals("hello", m.getJSONObject(1).getString("content"))
    }
}
