package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class QuickTest {
    @Test fun lowEnergyIsTurnedOnAndOffByVoice() {
        val noon = LocalTime.NOON
        for (said in listOf("low energy mode on", "Turn on low energy mode.", "low energy", "go to low energy mode", "switch to low energy", "turn low energy mode on", "enable low energy voice mode")) assertEquals(said, Quick.LowEnergy(true), Quick.read(said, noon))
        for (said in listOf("low energy mode off", "turn off low energy mode", "leave low energy mode", "turn low energy off", "stop low energy mode")) assertEquals(said, Quick.LowEnergy(false), Quick.read(said, noon))
        for (said in listOf("I have low energy today", "low power mode on", "what is low energy mode")) assertNull(said, Quick.read(said, noon) as? Quick.LowEnergy)
    }

    private val evening = LocalTime.of(21, 0)

    private fun read(
        said: String,
        now: LocalTime = evening,
    ) = Quick.read(said, now)

    private fun alike(
        want: Quick,
        vararg said: String,
    ) {
        for (s in said) assertEquals(s, want, read(s))
    }

    @Test fun theTorchAndTheVolume() {
        alike(Quick.Torch(true), "Turn on the flashlight.", "torch on", "Flashlight", "Can you turn the flashlight on please?")
        alike(Quick.Torch(false), "turn off the torch", "Flashlight off.")
        alike(Quick.Volume("up"), "louder", "Turn it up.", "volume up", "turn the volume up a bit", "make it a little louder")
        alike(Quick.Volume("down"), "Turn the music down", "quieter", "lower the volume")
        alike(Quick.Volume("40"), "Volume 40", "set the volume to forty percent", "volume to 40%")
        alike(Quick.Volume("5"), "volume 5 percent")
        alike(Quick.Volume("mute"), "Mute.", "mute the phone")
        alike(Quick.Volume("100"), "full volume", "volume to max")
        assertNull("ten of what?", read("volume ten"))
    }

    @Test fun music() {
        alike(Quick.Media("pause", true), "pause the music", "Stop the song.")
        alike(Quick.Media("pause", false), "pause")
        alike(Quick.Media("next", true), "next song", "skip this track", "Skip the song")
        alike(Quick.Media("previous", true), "previous song")
        alike(Quick.Media("play", true), "resume the podcast", "play the music")
        assertNull(read("play Taylor Swift"))
    }

    @Test fun timers() {
        alike(Quick.Timer(600), "Set a timer for 10 minutes.", "timer for ten minutes", "ten minute timer", "set a 10-minute timer", "Start a 10 minute timer please")
        alike(Quick.Timer(5_400), "timer for an hour and a half", "set a timer for one and a half hours", "a timer for 1 hour and 30 minutes", "timer for 90 minutes")
        alike(Quick.Timer(1_800), "half an hour timer", "set a timer for half an hour")
        alike(Quick.Timer(25 * 60), "timer twenty five minutes", "set a timer for twenty-five minutes")
        alike(Quick.Timer(90), "timer for a minute and 30 seconds", "timer for 90 seconds")
        for (no in listOf("set a timer", "timer for the pasta", "set a timer for 10 minutes and text Dana")) assertNull(no, read(no))
    }

    @Test fun alarmsRingAtTheNextTimeItIsThatOclock() {
        alike(Quick.Alarm(LocalTime.of(7, 0)), "set an alarm for 7", "wake me up at seven", "alarm for 7 am", "Wake me up at 7 a.m. tomorrow.", "set an alarm for 7 tomorrow morning", "set an alarm for tomorrow at 7")
        alike(Quick.Alarm(LocalTime.of(6, 30)), "wake me at 6:30", "set an alarm for six thirty", "alarm at 6:30 AM")
        alike(Quick.Alarm(LocalTime.of(22, 15)), "alarm for 10:15", "set an alarm for 10:15 pm tonight")
        alike(Quick.Alarm(LocalTime.NOON), "alarm for noon")
        assertEquals(Quick.Alarm(LocalTime.of(19, 0)), read("alarm for 7", LocalTime.of(14, 0)))
        assertNull("Android rings at the next 7, which is today", read("wake me up at 7 tomorrow", LocalTime.of(5, 0)))
        assertNull(read("set an alarm for 7 on Friday"))
        assertNull(read("alarm for 25"))
    }

    @Test fun questionsThePhoneKnowsTheAnswerTo() {
        alike(Quick.Fact.Time, "What time is it?", "what's the time")
        alike(Quick.Fact.Date, "what day is it today", "What's the date?")
        alike(Quick.Fact.Battery, "How's my battery?", "battery level", "how much battery do I have left", "check my battery")
        alike(Quick.Fact.Calls, "any missed calls?", "who called me")
        alike(Quick.Agenda(Quick.Agenda.Day.Next, vague = true), "What's next?")
        alike(Quick.Agenda(Quick.Agenda.Day.Next), "what's next today", "when's my next meeting", "what's my next appointment?")
        alike(Quick.Agenda(Quick.Agenda.Day.Tomorrow), "what do I have tomorrow", "what's on my calendar tomorrow?", "my schedule for tomorrow", "what does tomorrow look like")
        alike(Quick.Agenda(Quick.Agenda.Day.Today), "what's on my calendar", "what do I have going on today")
        alike(Quick.Texts(null), "any new texts?", "read me my last text", "do I have any texts")
        alike(Quick.Texts("dana"), "Any texts from Dana?", "what did Dana text me", "did Dana text me back")
    }

    @Test fun aroundThePhone() {
        alike(Quick.Go("back"), "Go back.")
        alike(Quick.Go("lock"), "lock the phone")
        alike(Quick.Go("quick-settings"), "open quick settings")
        alike(Quick.Open("google maps"), "Open Google Maps.")
        alike(Quick.Scroll("down", 3), "scroll down three times")
        alike(Quick.Quiet(true), "turn on do not disturb")
        alike(Quick.Quiet(false), "do not disturb off")
    }

    @Test fun anythingElseGoesToTheAgent() {
        for (said in listOf("", "what's on my screen", "turn on the lights", "text Dana I'm late", "what's next for the project", "find my torch", "explain volume overload", "what's the time in Tokyo", "how do timers work", "any messages from Dana about the clinic and what should I say")) {
            assertNull(said, read(said))
        }
    }

    @Test fun onlyHarmlessOnesWorkWhileLocked() {
        for (q in listOf("torch on", "timer for a minute", "volume up", "pause", "what time is it")) assertTrue(q, read(q)!!.harmless)
        for (q in listOf("any texts from Dana", "open Maps", "go back", "what's next", "any missed calls", "turn off do not disturb")) assertTrue(q, !read(q)!!.harmless)
    }
}
