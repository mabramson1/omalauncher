package dev.omalauncher.widgets.runtime

import dev.omalauncher.widgets.runtime.NotificationPictures.Shown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationPicturesTest {
    private val pictures = NotificationPictures<String>()

    private var loads = 0

    private fun shown(
        name: String,
        posted: Long,
        picture: String?,
    ) = Shown(name, posted) {
        loads++
        picture
    }

    private fun src(vararg shown: Shown<String>) = pictures.sources(shown.toList())

    @Test fun aNotificationReadAgainKeepsItsPictureWithoutLoadingItAgain() {
        val first = src(shown("a", 1, "cat")).getValue("a")!!
        val again = src(shown("a", 1, "cat, unparceled again"), shown("b", 2, "dog"))
        assertEquals(first, again.getValue("a"))
        assertEquals("cat", pictures[first])
        assertEquals("dog", pictures[again.getValue("b")!!])
        assertEquals(2, loads)
    }

    @Test fun aNotificationPostedAgainGetsItsNewPicture() {
        val first = src(shown("a", 1, "cat")).getValue("a")!!
        val next = src(shown("a", 2, "dog")).getValue("a")!!
        assertNotEquals(first, next)
        assertEquals("dog", pictures[next])
        assertNull(pictures[first])
    }

    @Test fun oneWithoutAPictureIsAskedOnce() {
        assertNull(src(shown("a", 1, null)).getValue("a"))
        assertNull(src(shown("a", 1, null)).getValue("a"))
        assertEquals(1, loads)
    }

    @Test fun aNotificationThatIsGoneLetsItsPictureGo() {
        val first = src(shown("a", 1, "cat")).getValue("a")!!
        assertEquals(emptyMap<String, String?>(), src())
        assertNull(pictures[first])
    }
}
