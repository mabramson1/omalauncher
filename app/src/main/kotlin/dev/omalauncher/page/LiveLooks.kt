package dev.omalauncher.page

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

internal class LiveLooks(
    dir: File,
    private val scope: CoroutineScope,
) {
    class Look(
        val picture: Bitmap,
        val at: Long,
    )

    private val files = LookFiles(dir)
    private val recent = LinkedHashMap<String, Look>()

    @MainThread
    fun recent(app: String): Look? = recent[app]

    @MainThread
    fun keep(
        app: String,
        picture: Bitmap,
    ) {
        remember(app, Look(picture, System.currentTimeMillis()))
        scope.launch(Dispatchers.IO) { runCatching { files.keep(app, picture.jpeg(LOOK_QUALITY)) } }
    }

    @MainThread
    suspend fun of(app: String): Look? =
        recent[app] ?: withContext(Dispatchers.IO) {
            val saved = files.of(app) ?: return@withContext null
            BitmapFactory.decodeByteArray(saved.jpeg, 0, saved.jpeg.size)?.let { Look(it, saved.at) }
        }?.also { remember(app, it) }

    private fun remember(
        app: String,
        look: Look,
    ) {
        recent.remove(app)
        recent[app] = look
        while (recent.size > MOST_REMEMBERED) recent.remove(recent.keys.first())
    }

    private companion object {
        const val LOOK_QUALITY = 80
        const val MOST_REMEMBERED = 4
    }
}

internal fun Bitmap.jpeg(quality: Int): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

internal fun Bitmap.showsNothing(): Boolean {
    val across = (0 until SAMPLES).map { it * (width - 1) / (SAMPLES - 1) }
    val down = (0 until SAMPLES).map { it * (height - 1) / (SAMPLES - 1) }
    return allOneColor(IntArray(SAMPLES * SAMPLES) { getPixel(across[it % SAMPLES], down[it / SAMPLES]) })
}

private const val SAMPLES = 12
