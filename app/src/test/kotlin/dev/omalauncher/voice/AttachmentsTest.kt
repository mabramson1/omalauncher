package dev.omalauncher.voice

import dev.omalauncher.voice.VoiceSession.Attachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AttachmentsTest {
    @Test
    fun aPictureAloneIsSomethingSaid() {
        assertTrue(VoiceSession.said(listOf(VoiceSession.Entry("you-image", "/x/a.png|/root/a.png"), VoiceSession.Entry("agent", "a cat"))))
        assertTrue(VoiceSession.said(listOf(VoiceSession.Entry("you", "hi"))))
        assertFalse(VoiceSession.said(listOf(VoiceSession.Entry("note", "about a widget"), VoiceSession.Entry("agent", "hello"))))
    }

    @Test
    fun nothingAttachedIsJustWhatWasSaid() {
        assertEquals("fix it", VoiceSession.withAttachments("fix it", emptyList()))
    }

    @Test
    fun picturesAndTextComeBeforeWhatWasSaid() {
        val parts = listOf(Attachment.Picture(File("/x/a.png"), "/root/.cache/omalauncher/voice-images/a.png"), Attachment.Pasted("error: boom"))
        assertEquals(
            "[The user attached a picture: /root/.cache/omalauncher/voice-images/a.png — look at it.]\n\n" +
                "[The user pasted this:]\n```\nerror: boom\n```\n\n" +
                "what's wrong here?",
            VoiceSession.withAttachments("what's wrong here?", parts),
        )
    }

    @Test
    fun pastedCodeBlocksDontEndTheFence() {
        val text = "see\n```kotlin\nval x = 1\n```"
        assertEquals("[The user pasted this:]\n````\n$text\n````", VoiceSession.withAttachments("", listOf(Attachment.Pasted(text))))
    }

    @Test fun recentVideoSaysHowManySecondsItShows() {
        val sheet = Attachment.Picture(File("/x/video.jpg"), "/root/.cache/video.jpg", video = 8_200)
        assertEquals(
            "[What the camera or screen showed over the last 9 seconds, as one picture of frames, oldest first, each labelled with its time: /root/.cache/video.jpg — look at it.]\n\nwhat is this?",
            VoiceSession.withAttachments("what is this?", listOf(sheet)),
        )
    }

    @Test fun aPictureSentWithTheMessageIsntReadFromAFile() {
        val shot = Attachment.Picture(File("/x/a.jpg"), "/root/.cache/a.jpg")
        assertEquals("[The user attached a picture, here with the message (also at /root/.cache/a.jpg).]\n\nhi", VoiceSession.withAttachments("hi", listOf(shot), inline = true))
    }

    @Test
    fun aGlanceAtTheScreenIsntSomethingTheUserAttached() {
        val glance = VoiceSession.Attachment.Picture(java.io.File("a.jpg"), "/a.jpg")
        val video = VoiceSession.Attachment.Picture(java.io.File("b.jpg"), "/b.jpg", video = 3_000)
        val photo = VoiceSession.Attachment.Picture(java.io.File("c.jpg"), "/c.jpg")
        assertEquals(true, VoiceSession.onlyGlanced(emptyList(), null))
        assertEquals(true, VoiceSession.onlyGlanced(listOf(glance, video), glance))
        assertEquals(false, VoiceSession.onlyGlanced(listOf(glance, photo), glance))
        assertEquals(false, VoiceSession.onlyGlanced(listOf(VoiceSession.Attachment.Pasted("x")), glance))
    }
}
