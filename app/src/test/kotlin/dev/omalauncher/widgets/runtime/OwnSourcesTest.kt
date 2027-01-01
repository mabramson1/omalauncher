package dev.omalauncher.widgets.runtime

import dev.omalauncher.skydive.LookUp.Found
import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnSourcesTest {
    @Test fun anEventKeepsItsPlaceAndItsEnd() {
        val event = Obj(mapOf("title" to Str("Stay at Hyatt"), "start" to Num(100.0), "end" to Num(200.0), "allDay" to Bool(true), "location" to Str("Key Largo")))
        assertEquals(Found(100_000, "Stay at Hyatt", "Key Largo", until = 200_000, allDay = true), eventFound(event))
    }

    @Test fun anEventsNotesLoseTheirMarkup() {
        val event = Obj(mapOf("title" to Str("Call"), "start" to Num(100.0), "end" to Num(200.0), "notes" to Str("<p>Gate <b>B22</b></p><br>Ref&nbsp;XK4&amp;9")))
        assertEquals("Gate B22 Ref XK4&9", eventFound(event).notes)
    }

    @Test fun aNotificationSaysItsAppAndAllItsMessages() {
        val chat =
            Obj(
                mapOf(
                    "app" to Str("Signal"), "title" to Str("Dana"), "text" to Str("see you"), "time" to Num(5.0),
                    "messages" to Lst(listOf(Obj(mapOf("sender" to Str("Dana"), "text" to Str("late checkout is fine"))), Obj(mapOf("text" to Str("see you"))))),
                ),
            )
        val mail = Obj(mapOf("app" to Str("Gmail"), "title" to Str("Hyatt"), "text" to Str("Your stay"), "time" to Num(6.0)))
        assertEquals(
            listOf(Found(5_000, "Signal: Dana", "Dana: late checkout is fine / see you"), Found(6_000, "Gmail: Hyatt", "Your stay")),
            notificationsFound(Obj(mapOf("available" to Bool(true), "items" to Lst(listOf(chat, mail))))),
        )
        assertNull("no access isn't the same as no notifications", notificationsFound(Obj(mapOf("available" to Bool(false)))))
    }

    @Test fun aTextSaysWhoWroteIt() {
        assertEquals(Found(7_000, "from Dana", "hi"), textFound(Obj(mapOf("name" to Str("Dana"), "address" to Str("+1"), "text" to Str("hi"), "time" to Num(7.0), "outgoing" to Bool(false)))))
        assertEquals(Found(7_000, "the user to +1", "hi"), textFound(Obj(mapOf("address" to Str("+1"), "text" to Str("hi"), "time" to Num(7.0), "outgoing" to Bool(true)))))
    }
}
