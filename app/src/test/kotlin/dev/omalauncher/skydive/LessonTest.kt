package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonTest {
    private var clock = 100_000L
    private val lesson = Lesson("order my coffee") { clock }

    private fun tap(label: String) = lesson.did(RouteStep(listOf("tap", "text", label))).also { clock += 1_000 }

    private fun words() = lesson.steps.map { it.words.joinToString(" ") }

    @Test fun anAppOpenedFromHomeIsOneStep() {
        lesson.inFront("a.home", "Home", home = true)
        clock += 5_000
        lesson.inFront("a.coffee", "Coffee", home = false)
        tap("Order")
        lesson.inFront("a.coffee", "Coffee", home = false)
        assertEquals(listOf("open Coffee", "tap text Order"), words())
    }

    @Test fun itStartsWithTheAppItWasStartedIn() {
        lesson.inFront("a.coffee", "Coffee", home = false)
        tap("Order")
        assertEquals("open Coffee", words().first())
    }

    @Test fun anAppThatATapLedToIsNoStepOfItsOwn() {
        lesson.inFront("a.mail", "Mail", home = false)
        tap("Share")
        lesson.inFront("a.chat", "Chat", home = false)
        tap("Dana")
        clock += 60_000
        lesson.inFront("a.music", "Music", home = false)
        assertEquals(listOf("open Mail", "tap text Share", "tap text Dana", "open Music"), words())
    }

    @Test fun lettersComeTogetherAsTheTextTheyEndedAs() {
        lesson.inFront("a.maps", "Maps", home = false)
        tap("Search here")
        for (t in listOf("p", "pi", "piz", "pizza")) lesson.typed(t, secret = false)
        assertEquals("fill pizza", words().last())
        tap("Joe's")
        assertEquals(listOf("open Maps", "tap text Search here", "fill pizza", "tap text Joe's"), words())
    }

    @Test fun aKeyboardThatClosesByItselfWasEnter() {
        lesson.inFront("a.maps", "Maps", home = false)
        tap("Search here")
        lesson.keyboard(true)
        lesson.typed("pizza", secret = false)
        lesson.keyboard(false)
        assertEquals(listOf("fill pizza", "key enter"), words().takeLast(2))
    }

    @Test fun aKeyboardThatWasOnlyDoneSubmittedNothing() {
        lesson.inFront("a.coffee", "Coffee", home = false)
        lesson.keyboard(true)
        lesson.typed("Matt", secret = false)
        lesson.keyboard(false, submits = false)
        assertEquals(listOf("open Coffee", "fill Matt"), words())
    }

    @Test fun nextOnTheKeyboardGoesToTheNextField() {
        lesson.inFront("a.shop", "Shop", home = false)
        lesson.keyboard(true)
        lesson.typed("Mat", secret = false, field = 1)
        lesson.typed("Matt", secret = false, field = 1)
        lesson.typed("Queens", secret = false, field = 2)
        assertEquals(listOf("open Shop", "fill Matt", "key enter", "fill Queens"), words())
    }

    @Test fun aKeyboardClosedByHandIsNothing() {
        lesson.inFront("a.maps", "Maps", home = false)
        lesson.keyboard(true)
        lesson.typed("pizza", secret = false)
        lesson.back()
        lesson.keyboard(false)
        assertEquals(listOf("open Maps", "fill pizza"), words())
        lesson.back()
        assertEquals("back", words().last())
    }

    @Test fun aFieldThatEmptiesItselfWasSent() {
        lesson.inFront("a.chat", "Chat", home = false)
        lesson.typed("on my way", secret = false)
        lesson.typed("", secret = false)
        assertEquals(listOf("open Chat", "fill on my way", "key enter"), words())
        lesson.typed("", secret = false)
        assertEquals(3, words().size)
    }

    @Test fun aPasswordEndsItAndIsNotKept() {
        lesson.inFront("a.bank", "Bank", home = false)
        tap("Password")
        lesson.typed("h", secret = true)
        lesson.typed("hunter2", secret = false)
        tap("Sign in")
        assertTrue(lesson.over)
        assertEquals(listOf("open Bank", "tap text Password"), words())
    }

    @Test fun aCardNumberIsAsSecretAsAPassword() {
        assertTrue(Lesson.secret("4111 1111 1111 1111", ""))
        assertTrue(Lesson.secret("1", "Card number"))
        assertTrue(Lesson.secret("a", "passwd_field"))
        assertTrue(Lesson.secret("1", "CVV"))
        assertFalse(Lesson.secret("(212) 555-0100", "Phone"))
        assertFalse(Lesson.secret("two shots", "Search"))
    }

    @Test fun aPasswordThatWasSeenBeforeItWasKnownIsForgotten() {
        lesson.inFront("a.shop", "Shop", home = false)
        lesson.typed("4111 1111 1111", secret = false)
        lesson.typed("4111 1111 1111 1", secret = true)
        assertEquals(listOf("open Shop"), words())
    }
}
