package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HabitsTest {
    @get:Rule val folder = TemporaryFolder()

    private var clock = 0L
    private val routes by lazy { Routes(File(folder.root, "r.json")) }
    private val habits by lazy { Habits(routes, { clock }) }

    private fun did(vararg words: String) = habits.did(RouteStep(words.toList()))

    private fun darkMode() {
        habits.heard("turn on dark mode", "a.home")
        did("open", "Settings")
        did("tap", "text", "Display")
        clock += 5_000
    }

    @Test fun whatWorkedIsLearnedOnceTheNextWordsDontObject() {
        darkMode()
        habits.turnOver()
        assertTrue(routes.all().isEmpty())
        habits.heard("thanks", "a.settings")
        assertEquals("turn on dark mode", routes.all().single().ask)
        assertFalse(routes.all().single().more)
    }

    @Test fun aCorrectionAnInterruptionOrAnOpenQuestionLearnsNothing() {
        darkMode()
        habits.turnOver()
        habits.heard("no, that's the wrong one", "a.settings")
        darkMode()
        habits.heard("what are you doing", "a.settings")
        habits.turnOver()
        darkMode()
        habits.spoil()
        habits.turnOver()
        habits.heard("thanks", "a.settings")
        habits.turnOver()
        darkMode()
        habits.turnOver()
        habits.heard("the second", "a.settings", toAQuestion = true)
        did("tap", "text", "Jazz")
        habits.turnOver()
        habits.end()
        assertTrue(routes.all().toString(), routes.all().isEmpty())
    }

    @Test fun aRequestSaidInTwoBreathsIsOne() {
        habits.heard("text Dana", "a.home")
        clock += 1_000
        habits.heard("I'm late", "a.home")
        assertEquals("text Dana I'm late", habits.said)
        did("open", "Messages")
        did("tap", "text", "Dana")
        did("type", "I'm late")
        habits.askedFirst()
        did("tap", "text", "Send")
        habits.turnOver()
        habits.end()
        val route = routes.all().single()
        assertEquals("text dana {1}", route.ask)
        assertEquals(3, route.steps.size)
        assertTrue(route.more)
        assertTrue(route.endsOpen)
    }

    @Test fun aSecondBreathCanTurnItAround() {
        darkMode()
        habits.turnOver()
        habits.heard("thanks", null)
        habits.turnOver()
        clock += 5_000
        habits.heard("don't", null)
        clock += 600
        habits.heard("turn on dark mode", null)
        assertEquals("don't turn on dark mode", habits.said)
        assertEquals(null, routes.match(habits.said!!, null))
    }

    @Test fun whatThePhoneDoesAtOnceAnywayIsntKept() {
        habits.heard("open Settings", "a.home")
        did("open", "Settings")
        habits.turnOver()
        clock += 5_000
        habits.heard("start a new chat", "a.chat")
        assertTrue(routes.all().isEmpty())
        did("tap", "text", "Menu")
        did("tap", "text", "New chat")
        habits.turnOver()
        habits.end()
        assertEquals("start a new chat", routes.all().single().ask)
    }

    @Test fun aReplayThatWasWrongIsForgottenAndNeverLearnedAgain() {
        darkMode()
        habits.turnOver()
        habits.heard("thanks", null)
        habits.turnOver()
        habits.heard("turn on dark mode", null)
        habits.replayed(routes.all().single())
        did("tap", "text", "Extra")
        habits.turnOver()
        clock += 5_000
        habits.heard("great", null)
        habits.turnOver()
        assertEquals(2, routes.all().single().steps.size)
        clock += 5_000
        habits.heard("turn on dark mode", null)
        habits.replayed(routes.all().single())
        habits.turnOver()
        habits.heard("no, undo that", null)
        assertTrue(routes.all().isEmpty())
    }

    @Test fun wordsThatComeAfterTheirStepsStillBelongToThem() {
        habits.called("a.home", early = false)
        did("open", "Settings")
        habits.heard("turn on", "a.settings", early = false)
        habits.called("a.settings", early = false)
        did("tap", "text", "Display")
        habits.heard("dark mode", "a.settings", early = false)
        habits.turnOver()
        clock += 5_000
        habits.called("a.settings", early = false)
        habits.end()
        assertEquals("turn on dark mode", routes.all().single().ask)
        assertEquals(2, routes.all().single().steps.size)
    }

    @Test fun aQuestionAtTheEndMeansItIsntDone() {
        for (open in listOf("Which Dana do you mean?", "Do you want the first one?")) assertTrue(open, Habits.leavesItOpen(open))
        for (done in listOf("Done! Anything else?", "It's on. What's next?", "Dark mode is on.")) assertFalse(done, Habits.leavesItOpen(done))
    }
}
