package dev.omalauncher.page

import org.junit.Assert.assertEquals
import org.junit.Test

class BoxRateTest {
    @Test fun aBoxRunsAsFastAsTheScreenUnlessLimited() {
        assertEquals(120f, boxRate("screen", 120f), 0f)
        assertEquals(60f, boxRate("60", 120f), 0f)
        assertEquals(15f, boxRate("15", 120f), 0f)
    }

    @Test fun aLimitNeverRaisesIt() = assertEquals(48f, boxRate("60", 48f), 0f)
}
