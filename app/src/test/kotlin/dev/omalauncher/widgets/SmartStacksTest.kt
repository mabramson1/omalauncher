package dev.omalauncher.widgets

import dev.omalauncher.system.Routines
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartStacksTest {
    private val minute = 60L
    private val now = 30_000_000 * minute

    private fun event(
        inMinutes: Long,
        lasts: Long = 30,
    ): Value =
        Obj(mapOf("title" to Str("Clinic"), "start" to Num((now + inMinutes * minute).toDouble()), "end" to Num((now + (inMinutes + lasts) * minute).toDouble())))

    private fun moments(
        vararg events: Value,
        plays: Boolean = false,
        level: Int? = null,
    ) = SmartStacks.moments(now, Routines.happenings(Obj(mapOf("events" to Lst(events.toList())))), plays, level)

    @Test fun whatsMostPressingComesFirst() {
        assertEquals(listOf(Moment.Meeting, Moment.LowBattery, Moment.Music), moments(event(10), plays = true, level = 15))
        assertEquals(listOf(Moment.LowBattery, Moment.Music, Moment.Meeting), moments(event(50), plays = true, level = 15))
        assertEquals(listOf(Moment.Music), moments(event(90), plays = true, level = 80))
        assertEquals(emptyList<Moment>(), moments(event(-30), event(-600, lasts = 24 * 60)))
    }

    private fun widget(
        key: String,
        body: String = "",
    ) = WidgetItem(WidgetSpec(File(key), key.removeSuffix(".owl"), 1, 0, Compiler.compile("widget {\n meta { owl: 29 }\n $body\n Text { text: \"x\" }\n}")))

    private val members =
        listOf(
            widget("clock.owl"),
            widget("day.owl", "source c = android.calendar"),
            widget("fetch.owl", "source b = android.battery\n source d = android.device\n source s = android.system"),
            widget("player.owl", "source m = android.media"),
            widget("battery.owl", "source b = android.battery"),
        )
    private val stack = StackEntry("s", 1, members.map { it.key }, smart = true)

    @Test fun aSmartStackTurnsToTheWidgetThatFits() {
        assertEquals(1, Stacks.lead(stack, members, listOf(Moment.Meeting, Moment.Music), null))
        assertEquals(3, Stacks.lead(stack, members, listOf(Moment.Music), null))
        assertEquals("the one that's about nothing else", 4, Stacks.lead(stack, members, listOf(Moment.LowBattery), null))
        assertEquals("nothing fits the first", 1, Stacks.lead(stack, members.take(2), listOf(Moment.LowBattery, Moment.Meeting), null))
        assertNull(Stacks.lead(stack, members, emptyList(), null))
        assertNull(Stacks.lead(stack.copy(smart = false), members, listOf(Moment.Meeting), null))
    }

    @Test fun anAndroidWidgetFitsByItsName() {
        assertTrue(Moment.Meeting.fits("com.google.android.calendar/.Widget", null) > 0)
        assertEquals(0, Moment.Meeting.fits("com.android.deskclock/.Clock", null))
        assertTrue("the app that plays wins", Moment.Music.fits("com.other/.Tunes", "com.other") > Moment.Music.fits("com.spotify.music/.Widget", "com.other"))
    }

    @Test fun aLedStackShowsItsLeaderAndKeepsWhatWasPicked() {
        val item = Stacks.group(listOf(stack), members, { e, m -> Stacks.lead(e, m, listOf(Moment.Meeting), null) }) { it.page }.single() as StackItem
        assertEquals("day.owl", item.top.key)
        assertTrue(item.led)
        assertEquals(0, stack.shown)
    }
}
