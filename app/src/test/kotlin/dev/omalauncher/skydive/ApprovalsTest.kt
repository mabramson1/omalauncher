package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalsTest {
    private var clock = 0L
    private val a = Approvals { clock }

    @Test fun oneYesCoversTheRestOfTheTask() {
        a.requested("order me a large latte", fresh = true)
        assertFalse(a.covers("Place order"))
        a.yes("Place order")
        for (next in listOf("Place order", "Pay now", "Buy", "Confirm", "Order now")) assertTrue(next, a.covers(next))
        assertFalse(a.covers("Delete account"))
        assertFalse(a.covers("Send"))
    }

    @Test fun aYesEndsWithTheNextRequestAndAfterAWhile() {
        a.yes("Send")
        assertTrue(a.covers("Send"))
        a.requested("now delete it", fresh = true)
        assertFalse(a.covers("Send"))
        a.yes("Buy now")
        clock += 3 * 60_000
        assertFalse(a.covers("Buy now"))
    }

    @Test fun aYesToGeminisOwnQuestionCountsToo() {
        a.answered("yeah go ahead", "It's $14.20. Should I place the order?")
        assertTrue(a.covers("Place your order"))
        a.begin()
        a.answered("yes", "Do you want me to send it to Dana?")
        assertTrue(a.covers("Send"))
        a.begin()
        a.answered("yes", "I like your shirt.")
        assertFalse(a.covers("Send"))
        a.asks("Delete message")
        a.answered("yep", "")
        assertTrue(a.covers("Delete"))
        a.answered("no, stop", "")
        assertFalse(a.covers("Delete"))
    }

    @Test fun aYesToAnotherQuestionAllowsNothing() {
        for (other in listOf("Do you want me to read you the message?", "Is that the order you mean?", "Did Dana reply?", "Want me to open the call log?", "Should I look at the text?")) {
            a.begin()
            a.answered("yes", other)
            for (button in listOf("Send", "Place order", "Call", "Pay")) assertFalse("$other $button", a.covers(button))
        }
        a.begin()
        a.answered("yes", "Send it to Dana?")
        assertTrue(a.covers("Send"))
        a.asks("Buy now")
        clock += 3 * 60_000
        a.answered("yes", "Is it raining?")
        assertFalse(a.covers("Buy now"))
    }

    @Test fun aYesToConfirmingDoesntCoverBlockingOrInstalling() {
        a.yes("Confirm")
        assertTrue(a.covers("Confirm"))
        for (other in listOf("Install", "Block", "Sign out", "Send")) assertFalse(other, a.covers(other))
        a.yes("Send")
        assertFalse(a.covers("Block"))
    }

    @Test fun aButtonTheUserNamedOutLoudIsPressed() {
        a.pressed("send")
        assertTrue(a.covers("Send"))
        a.pressed("place order")
        assertFalse(a.covers("Place order"))
    }

    @Test fun whatWasPlainlyAskedForNeedsNoQuestionUnlessItCostsSendsOrDeletes() {
        a.requested("call my mom", fresh = true)
        assertTrue(a.covers("Call"))
        a.requested("log me out of this and unsubscribe from their emails", fresh = true)
        assertTrue(a.covers("Sign out"))
        assertTrue(a.covers("Unsubscribe"))
        assertFalse(a.covers("Install"))
        a.requested("send Dana I'm late, buy the shoes and delete the photo", fresh = true)
        for (still in listOf("Send", "Buy now", "Delete")) assertFalse(still, a.covers(still))
    }

    @Test fun stopAskingIsRememberedButNotForMoneyOrDeleting() {
        a.answered("yes, and stop asking me", "Should I send it?")
        a.requested("text Sam too", fresh = true)
        assertTrue(a.covers("Send"))
        assertFalse(a.covers("Pay now"))
        assertFalse(a.covers("Delete"))
    }

    @Test fun anAppTheUserNamedMayBeUsed() {
        a.requested("open DoorDash and find pad thai on Amazon", fresh = true)
        assertTrue(a.coversApp("DoorDash"))
        assertTrue(a.coversApp("Amazon Shopping"))
        assertFalse(a.coversApp("Chase"))
        assertFalse(a.coversApp("Google Pay"))
        a.yesToApp("Chase")
        assertTrue(a.coversApp("Chase"))
    }

    @Test fun kindsAreTold() {
        assertEquals(Approvals.Kind.Pay, Approvals.kindOf("Place your order"))
        assertEquals(Approvals.Kind.Send, Approvals.kindOf("send what's typed"))
        assertEquals(Approvals.Kind.Delete, Approvals.kindOf("btn delete"))
        assertEquals(Approvals.Kind.Call, Approvals.kindOf("Video call"))
        assertEquals(Approvals.Kind.Other, Approvals.kindOf("Confirm"))
    }
}
