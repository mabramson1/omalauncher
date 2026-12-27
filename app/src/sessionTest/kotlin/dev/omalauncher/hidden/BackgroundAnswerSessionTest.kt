package dev.omalauncher.hidden

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import dev.omalauncher.system.ScreenApps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackgroundAnswerSessionTest {
    private val app = RuntimeEnvironment.getApplication()
    private val background = Background(app, CoroutineScope(Dispatchers.Unconfined), { error("not here") }, ScreenApps(app), { _, _ -> error("not here") }, { emptyList() }, { null })
    private val news = BackgroundNews(app, background)

    private fun asked(q: Background.Question): Notification {
        Background::class.java.getDeclaredMethod("setQuestion", Background.Question::class.java).apply { isAccessible = true }.invoke(background, q)
        news.asks(q)
        return shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(BackgroundNews.ID + 1)
    }

    private fun Notification.press(button: Int) = shadowOf(actions[button].actionIntent).savedIntent.let { background.answer(it.action!!, it.identifier) }

    @Test fun aYesCountsOnlyForTheQuestionItsNotificationShowed() {
        val open = Background.Question("Open Shop?", Background.Asks.App)
        val before = asked(open)
        val pay = Background.Question("Press Pay now?", Background.Asks.YesNo)
        val now = asked(pay)
        for (button in before.actions.indices) before.press(button)
        assertFalse("a button of the question before must not answer this one", pay.reply.isCompleted)
        assertFalse(open.reply.isCompleted)
        now.press(0)
        assertTrue(pay.reply.isCompleted)
    }

    @Test fun typedWordsBelongToTheirQuestionToo() {
        val size = Background.Question("Which size?", Background.Asks.Words)
        val before = asked(size)
        val color = Background.Question("Which color?", Background.Asks.Words)
        val now = asked(color)
        assertEquals(size.id, shadowOf(before.actions.single().actionIntent).savedIntent.identifier)
        assertEquals(color.id, shadowOf(now.actions.single().actionIntent).savedIntent.identifier)
        background.answer("blue", null)
        assertFalse("an answer that names no question is dropped", color.reply.isCompleted)
    }
}
