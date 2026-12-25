package dev.omalauncher

import dev.omalauncher.AskScreenActivity.Answer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AssistTest {
    @Test
    fun theOrbComesAfterALookAtTheScreen() = assertEquals(Answer.OrbAfterLooking, Answer.to(live = false, locked = false, skydiveFirst = false))

    @Test
    fun skydiveComesWhenHiOmaGetsIt() = assertEquals(Answer.Skydive, Answer.to(live = false, locked = false, skydiveFirst = true))

    @Test
    fun aLockedPhoneGetsTheOrbThatAsksToUnlock() = assertEquals(Answer.OrbAtOnce, Answer.to(live = false, locked = true, skydiveFirst = true))

    @Test
    fun withoutScreenAccessItJustListens() = assertEquals(Answer.OrbAtOnce, Answer.to(live = false, locked = null, skydiveFirst = true))

    @Test
    fun aSkydiveThatListensGoesOn() = assertEquals(Answer.AlreadyListening, Answer.to(live = true, locked = false, skydiveFirst = false))

    @Test
    fun theAssistantKeepsTheNamePhonesKnow() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val actions = manifest.getElementsByTagName("action")
        val answering =
            (0 until actions.length)
                .map { actions.item(it) as Element }
                .filter { it.getAttribute("android:name") == "android.intent.action.ASSIST" }
                .map { it.parentNode.parentNode as Element }
        assertEquals(listOf(".AssistActivity" to ".AskScreenActivity"), answering.map { it.getAttribute("android:name") to it.getAttribute("android:targetActivity") })
    }
}
