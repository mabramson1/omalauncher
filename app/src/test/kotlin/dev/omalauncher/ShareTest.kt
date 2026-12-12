package dev.omalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTest {
    @Test fun aSharedTextGoesInThePrompt() {
        assertEquals("summarize it\n\nSubject: Re: K 6.1\n\nShared text:\nrecheck in AM", Shared.prompt("summarize it", "Re: K 6.1", "recheck in AM", emptyList()))
        assertTrue(Shared.prompt("  ", null, "x", emptyList()).startsWith("Look at what I shared"))
    }

    @Test fun aLongTextOrAFileGoesByItsPath() {
        val long = "a".repeat(Shared.INLINE_TEXT + 1)
        val p = Shared.prompt("key points", null, long, listOf("/root/Downloads/shared/1/shared.txt", "/root/Downloads/shared/1/paper.pdf"))
        assertTrue(long !in p)
        assertTrue(p.endsWith("Shared files, in this Linux:\n/root/Downloads/shared/1/shared.txt\n/root/Downloads/shared/1/paper.pdf"))
    }
}
