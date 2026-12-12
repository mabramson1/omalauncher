package dev.omalauncher.linux

import dev.omalauncher.linux.PhoneGate.Gate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneGateTest {
    @Test fun actingAsTheUserAsksFirst() {
        for ((name, first) in listOf("sms" to "send", "notification" to "reply", "notification" to "action", "notification" to "clear", "calls" to "call", "calls" to "delete")) {
            assertEquals("$name $first", Gate.Ask, PhoneGate.gate(name, first))
        }
    }

    @Test fun harmlessOnesGoStraightThrough() {
        for ((name, first) in listOf("media" to "play", "torch" to null, "dnd" to null, "open" to "com.app", "notification" to "dismiss", "sms" to "open", "calls" to "contact", "notify" to "hi")) {
            assertEquals("$name $first", Gate.Free, PhoneGate.gate(name, first))
        }
    }

    @Test fun whatOnlyAWidgetMayDoIsRefused() {
        for ((name, first) in listOf("run" to "rm -rf ~", "typeText" to "x", "pressKey" to "ctrl+c", "terminal" to "ls", "sms" to "blast", "calls" to null, "notification" to null)) {
            assertNull("$name $first", PhoneGate.gate(name, first))
        }
    }
}
