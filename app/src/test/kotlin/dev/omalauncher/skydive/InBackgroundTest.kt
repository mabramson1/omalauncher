package dev.omalauncher.skydive

import dev.omalauncher.skydive.InBackground.Show
import dev.omalauncher.skydive.InBackground.Stop
import dev.omalauncher.skydive.InBackground.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InBackgroundTest {
    private fun reads(
        said: String,
        as_: InBackground?,
    ) = assertEquals(said, as_, InBackground.read(said))

    @Test fun whatToDoIsWhatsLeft() {
        reads("Find the cheapest flight to Miami in the background.", Work("Find the cheapest flight to Miami"))
        reads("In the background, open X and tell me what's trending", Work("open X and tell me what's trending"))
        reads("Can you do this in the background: order my usual from Starbucks?", Work("order my usual from Starbucks?"))
        reads("please check my Amazon order in the back ground for me", Work("check my Amazon order"))
        reads("look up the score on the hidden screen", Work("look up the score"))
        reads("check my Amazon order in the background", Work("check my Amazon order"))
        reads("cancel my Uber in the background", Work("cancel my Uber"))
        reads("open Spotify in the background", Work("open Spotify"))
    }

    @Test fun aloneItMeansWhatsGoingOn() {
        for (said in listOf("Do this in the background.", "do it in the background please", "In the background", "Can you continue in the background?", "Finish that in the background", "put it on the hidden screen")) reads(said, Work(""))
    }

    @Test fun itCanBeStoppedAndShown() {
        reads("Stop the background task", Stop)
        reads("cancel what you're doing in the background", Stop)
        reads("stop everything in the background", Stop)
        reads("Show me the background screen.", Show)
        reads("show me what you're doing in the background", Show)
        reads("What are you doing in the background?", Show)
        reads("how's the background task going", Show)
    }

    @Test fun otherBackgroundsArentMeant() {
        for (said in listOf("Change my wallpaper background to blue", "Who is that in the background?", "What's that in the background of this photo", "Remove the background", "open Chrome", "stop")) assertNull(said, InBackground.read(said))
    }
}
