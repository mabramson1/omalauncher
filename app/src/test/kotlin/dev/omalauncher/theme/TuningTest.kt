package dev.omalauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TuningTest {
    private val changed: Map<Setting<*>, Any> =
        mapOf(
            Style.FRAME_RATE to "max",
            Style.ANIMATION_SPEED to "fast",
            Style.FROST_STRENGTH to 12.0,
            Style.ON_BATTERY to "less",
            Style.BOX_RATE to "30",
            Style.BOXES_LIVE to 2,
            Style.BOX_TRIM_TOP to 0.1,
            Style.BOX_TRIM_BOTTOM to 0.05,
            Style.BOX_TINT to 0.5,
            Style.BOX_IDLE to "freeze",
            Style.BOX_IDLE_AFTER to 10,
            Style.ICON_SIZE to 0.8,
            Style.LABEL_SIZE to 1.2,
            Style.BAR_SIZE to 1.2,
            Style.BAR_RAISE to 24.0,
            Style.STRIP_SIZE to 0.9,
            Style.STRIP_PLACE to "below",
            Style.DRAWER_COLUMNS to 5,
            Style.DRAWER_SORT to "used",
            Style.DRAWER_DENSITY to "compact",
            Style.GESTURE_SENSITIVITY to 1.5,
            Style.EDGE_STRIP to 36.0,
            Style.HAPTICS to "strong",
            Style.PEN_TAP to "voice",
            Style.PEN_CLICK to "drawer",
            Style.PEN_DOUBLE_CLICK to "lock",
        )

    @Suppress("UNCHECKED_CAST")
    private fun Style.put(
        setting: Setting<*>,
        value: Any,
    ) = with(setting as Setting<Any>, value)

    @Test fun everyNewSettingIsSavedAndComesBack() {
        val style = changed.entries.fold(Style()) { s, (setting, value) -> s.put(setting, value) }
        val table = StyleFile.encode(emptyMap(), style)
        for ((setting, value) in changed) {
            assertTrue(setting.key, setting in StyleFile.ALL)
            assertEquals(setting.key, (value as? Int)?.toDouble() ?: value, (table[setting.key] as? Int)?.toDouble() ?: table[setting.key])
        }
        val again = StyleFile.decode(Toml.parse(Toml.write(table)))
        assertEquals(emptyList<String>(), again.problems)
        assertEquals(style, again.style)
    }

    @Test fun theDefaultsWriteNothingAndTheirFileReadsBack() {
        assertEquals(setOf(StyleFile.VERSION_KEY), StyleFile.encode(emptyMap(), Style()).keys)
        val read = StyleFile.decode(Toml.parse(StyleFile.defaultsText()))
        assertEquals(emptyList<String>(), read.problems)
        assertEquals(Style(), read.style)
    }

    @Test fun balancedIsHowItAlwaysWas() {
        assertEquals(Preset.Balanced, Preset.of(Style()))
        assertEquals(Style(), Preset.Balanced.on(Style()))
    }

    @Test fun aPresetSetsItsOwnSettingsOnly() {
        val mine = Style().with(Style.ICON_SIZE, 0.8).with(Style.COLUMNS, 5).with(Style.TILE_FROST, true)
        for (preset in Preset.entries) {
            val style = preset.on(mine)
            assertEquals(preset, Preset.of(style))
            assertEquals(0.8, style[Style.ICON_SIZE], 0.0)
            assertEquals(5, style[Style.COLUMNS])
        }
        assertEquals(mine, Preset.Balanced.on(Preset.Battery.on(mine)))
        assertNull("changed by hand", Preset.of(Preset.Max.on(mine).with(Style.BOX_RATE, "15")))
    }

    @Test fun resettingAPageLeavesTheOthersAlone() {
        val style = Style().with(Style.HAPTICS, "off").with(Style.EDGE_STRIP, 40.0).with(Style.DRAWER_COLUMNS, 7)
        val after = style.reset(listOf(Style.HAPTICS, Style.EDGE_STRIP))
        assertEquals("normal", after[Style.HAPTICS])
        assertEquals(26.0, after[Style.EDGE_STRIP], 0.0)
        assertEquals(7, after[Style.DRAWER_COLUMNS])
        assertFalse(after.differs(listOf(Style.HAPTICS, Style.EDGE_STRIP)))
        assertTrue(after.differs(listOf(Style.DRAWER_COLUMNS)))
    }

    @Test fun presetsFollowTheChargerAndTheBatteryOnlyWhenAskedTo() {
        val off = Style()
        assertNull(Preset.now(off, plugged = true, level = 5))
        val on = off.with(Style.AUTO_PRESET, true)
        assertEquals(Preset.Max, Preset.now(on, plugged = true, level = 5))
        assertEquals(Preset.Battery, Preset.now(on, plugged = false, level = 20))
        assertNull(Preset.now(on, plugged = false, level = 21))
        assertNull(Preset.now(on, plugged = false, level = null))
        assertNull(Preset.now(on.with(Style.AUTO_CHARGING, "own"), plugged = true, level = 5))
        assertEquals(Preset.Balanced, Preset.now(on.with(Style.AUTO_CHARGING, "balanced"), plugged = true, level = 90))
        assertNull(Preset.now(on.with(Style.AUTO_BELOW, 0), plugged = false, level = 1))
    }

    @Test fun aPresetThatCountsByItselfLeavesTheSettingsAlone() {
        val mine = Style().with(Style.FRAME_RATE, "60").with(Style.BOXES_LIVE, 3).with(Style.AUTO_PRESET, true)
        val before = LauncherStyle.style
        try {
            LauncherStyle.style = mine
            LauncherStyle.auto = Preset.Max
            assertEquals("max", LauncherStyle.tuned[Style.FRAME_RATE])
            assertEquals(mine, LauncherStyle.style)
            LauncherStyle.auto = null
            assertEquals(mine, LauncherStyle.tuned)
        } finally {
            LauncherStyle.auto = null
            LauncherStyle.style = before
        }
    }
}
