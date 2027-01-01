package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicsTest {
    private var clock = 0L
    private var choice = MicChoice.Auto
    private var worn = true
    private val mics = Mics({ choice }, { worn }) { clock }

    @Test fun withThePhoneAtHandItsOwnMicrophoneListens() {
        assertFalse(mics.headset(phoneAtHand = true))
        assertTrue("in a pocket the earbuds are closer", mics.headset(phoneAtHand = false))
    }

    @Test fun aFaintVoiceMovesToTheEarbudsForAWhile() {
        mics.heard(6f, byHeadset = false)
        assertTrue(mics.headset(phoneAtHand = true))
        clock = Mics.FAINT_MS + 1
        assertFalse(mics.headset(phoneAtHand = true))
        mics.heard(6f, byHeadset = false)
        mics.heard(25f, byHeadset = false)
        assertFalse("heard well since", mics.headset(phoneAtHand = true))
    }

    @Test fun theUsersPickCounts() {
        choice = MicChoice.Headset
        assertTrue(mics.headset(phoneAtHand = true))
        choice = MicChoice.Phone
        mics.heard(2f, byHeadset = false)
        assertFalse(mics.headset(phoneAtHand = false))
    }

    @Test fun aCarKitOrASpeakerKeepsItsOwnMicrophone() {
        worn = false
        assertTrue(mics.headset(phoneAtHand = true))
        choice = MicChoice.Phone
        assertTrue("the phone's own would hear the speaker", mics.headset(phoneAtHand = true))
    }

    @Test fun clarityIsTheVoiceOverTheRoom() {
        val c = Clarity()
        assertNull(c.db())
        repeat(50) { c.add(0.001f, speaking = false) }
        repeat(50) { c.add(0.1f, speaking = true) }
        assertEquals(40f, c.db()!!, 0.5f)
    }
}
