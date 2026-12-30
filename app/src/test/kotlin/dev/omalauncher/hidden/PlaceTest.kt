package dev.omalauncher.hidden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceTest {
    private val tasks =
        """
        RootTask id=74 bounds=[0,0][720,1280] displayId=0 userId=0
         configuration={1.0 310mcc260mnc}
          taskId=74: dev.omalauncher/dev.omalauncher.MainActivity bounds=[0,0][720,1280] userId=0 visible=true topActivity=ComponentInfo{dev.omalauncher/dev.omalauncher.MainActivity}

        RootTask id=71 bounds=[0,0][720,1280] displayId=4 userId=0
         configuration={1.0 310mcc260mnc}
          taskId=71: com.twitter.android/com.twitter.android.Main bounds=[0,0][720,1280] userId=0 visible=false topActivity=ComponentInfo{com.twitter.android/com.twitter.android.Main}

        RootTask id=88 bounds=[0,0][720,1280] displayId=4 userId=0
         configuration={1.0 310mcc260mnc}
          taskId=88: org.chromium.chrome/org.chromium.chrome.browser.ChromeTabbedActivity bounds=[0,0][720,1280] userId=0 visible=true topActivity=ComponentInfo{org.chromium.chrome/org.chromium.chrome.browser.ChromeTabbedActivity}
        """.trimIndent()

    @Test
    fun theAppShowingOnTheHiddenScreenIsFound() = assertEquals("org.chromium.chrome", topApp(tasks, 4))

    @Test
    fun aScreensTasksAreFoundByApp() {
        assertEquals(listOf(71 to "com.twitter.android", 88 to "org.chromium.chrome"), tasksOn(tasks, 4))
        assertEquals(emptyList<Pair<Int, String>>(), tasksOn(tasks, 40))
    }

    @Test
    fun anotherScreensAppIsntTaken() {
        assertEquals("dev.omalauncher", topApp(tasks, 0))
        assertNull(topApp(tasks, 5))
        assertNull(topApp(tasks, 40))
    }
}
