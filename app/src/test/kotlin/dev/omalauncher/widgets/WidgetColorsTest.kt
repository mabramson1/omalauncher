package dev.omalauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetColorsTest {
    @Test fun namesEveryShadeOfEveryFamily() {
        val colors = WidgetColors.system(0xFF7AA2F7.toInt(), 0xFF1A1B26.toInt())
        assertEquals(5 * 13, colors.size)
        for (family in listOf("accent1", "accent2", "accent3", "neutral1", "neutral2")) {
            assertEquals(0xFFFFFFFF.toInt(), colors["system_${family}_0"])
            assertEquals(0xFF000000.toInt(), colors["system_${family}_1000"])
        }
    }

    @Test fun shadesGetDarkerAndKeepTheAccentsHue() {
        val colors = WidgetColors.system(0xFF7AA2F7.toInt(), 0xFF1A1B26.toInt())
        val lightness = WidgetColors.SHADES.map { WidgetColors.hsl(colors.getValue("system_accent1_$it")).third }
        assertEquals(lightness.sortedDescending(), lightness)
        val hue = WidgetColors.hsl(colors.getValue("system_accent1_500")).first
        assertTrue("$hue", kotlin.math.abs(hue - WidgetColors.hsl(0xFF7AA2F7.toInt()).first) < 3f)
    }

    @Test fun roundTripsHsl() {
        for (c in listOf(0xFF7AA2F7.toInt(), 0xFF1A1B26.toInt(), 0xFFFF0000.toInt(), 0xFF808080.toInt())) {
            val (h, s, l) = WidgetColors.hsl(c)
            val back = WidgetColors.argb(h, s, l)
            for (shift in listOf(16, 8, 0)) assertTrue(kotlin.math.abs((c shr shift and 0xff) - (back shr shift and 0xff)) <= 1)
        }
    }
}
