package dev.omalauncher.page

import org.junit.Assert.assertEquals
import org.junit.Test

class AwakeBoxesTest {
    private var most = 0
    private var idleAfter: Long? = null
    private val boxes = AwakeBoxes<String>({ most }, { idleAfter })

    @Test fun allInSightRunUnlessLimited() {
        for ((i, box) in listOf("a", "b", "c").withIndex()) boxes.inSight(box, i.toLong())
        assertEquals(emptySet<String>(), boxes.asleep(10))
        most = 2
        assertEquals("the ones there first keep running", setOf("c"), boxes.asleep(10))
    }

    @Test fun aTapWakesOneAndPutsTheLeastUsedToSleep() {
        most = 2
        for (box in listOf("a", "b", "c")) boxes.inSight(box, 1)
        boxes.touched("c", 5)
        assertEquals(setOf("b"), boxes.asleep(10))
        boxes.touched("b", 6)
        assertEquals(setOf("a"), boxes.asleep(10))
        boxes.gone("c")
        assertEquals(emptySet<String>(), boxes.asleep(10))
    }

    @Test fun nobodyTouchingFreezesThemUntilOneIsTapped() {
        idleAfter = 1_000
        boxes.inSight("a", 0)
        boxes.inSight("b", 0)
        assertEquals(emptySet<String>(), boxes.asleep(999))
        assertEquals(setOf("a", "b"), boxes.asleep(1_000))
        boxes.touched("a", 1_500)
        assertEquals("the other stays a picture", setOf("b"), boxes.asleep(1_600))
        boxes.homeTouched(1_700)
        assertEquals("a touch elsewhere keeps a running one running", setOf("b"), boxes.asleep(2_600))
        assertEquals(setOf("a", "b"), boxes.asleep(2_700))
    }

    @Test fun comingBackToThePageStartsThemAgain() {
        idleAfter = 1_000
        boxes.inSight("a", 0)
        assertEquals(setOf("a"), boxes.asleep(5_000))
        boxes.gone("a")
        boxes.inSight("a", 6_000)
        assertEquals(emptySet<String>(), boxes.asleep(6_500))
    }

    @Test fun itSaysWhenToLookAgain() {
        assertEquals(null, boxes.nextAt(0))
        idleAfter = 1_000
        assertEquals(null, boxes.nextAt(0))
        boxes.inSight("a", 200)
        assertEquals(1_200L, boxes.nextAt(300))
        assertEquals(null, boxes.nextAt(1_300))
    }
}
