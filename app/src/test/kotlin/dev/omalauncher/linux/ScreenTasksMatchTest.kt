package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenTasksMatchTest {
    @Test fun whatYouSayFindsTheSavedTaskItNames() {
        val dir = kotlin.io.path.createTempDirectory("tasks").toFile()
        val tasks = ScreenTasks(dir)
        tasks.save("my usual", listOf(listOf("open", "org.food")))
        tasks.save("workout playlist", listOf(listOf("open", "org.music")))
        assertEquals("my usual", tasks.match("Order my usual please"))
        assertEquals("my usual", tasks.match("usual"))
        assertEquals("workout playlist", tasks.match("Start my workout playlist."))
        assertNull(tasks.match("what's the weather"))
        assertNull(tasks.match("find a playlist for my workout tomorrow morning"))
        assertNull(tasks.match(""))
        dir.deleteRecursively()
    }
}
