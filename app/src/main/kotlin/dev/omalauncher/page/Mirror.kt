package dev.omalauncher.page

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class Mirror(
    private val scope: CoroutineScope,
    private val helper: () -> IPageHelper?,
) {
    private class Shown(
        val by: IPageHelper,
        val screen: Pair<Int, Int>,
        width: Int,
        height: Int,
    ) {
        private val thread = HandlerThread("mirror").apply { start() }
        private var last: Image? = null
        private val reader =
            ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, IMAGES).apply {
                setOnImageAvailableListener({ take(it) }, Handler(thread.looper))
            }

        val surface get() = reader.surface

        @Synchronized
        private fun take(from: ImageReader) {
            val next = runCatching { from.acquireLatestImage() }.getOrNull() ?: return
            last?.close()
            last = next
        }

        @Synchronized
        fun picture(): Bitmap? {
            val image = last ?: return null
            val plane = image.planes[0]
            val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
            wide.copyPixelsFromBuffer(plane.buffer.duplicate())
            if (wide.width == image.width) return wide
            return Bitmap.createBitmap(wide, 0, 0, image.width, image.height).also { wide.recycle() }
        }

        @Synchronized
        fun close() {
            last?.close()
            last = null
            reader.close()
            thread.quitSafely()
        }
    }

    private var shown: Shown? = null
    private var idle: Job? = null
    private var refusedBy: IPageHelper? = null

    @Synchronized
    fun picture(screen: Pair<Int, Int>): Bitmap? {
        val by = helper()?.takeIf { it !== refusedBy } ?: return null
        idle?.cancel()
        idle =
            scope.launch(Dispatchers.IO) {
                delay(IDLE_MS)
                stop()
            }
        shown?.takeIf { it.by === by && it.screen == screen }?.let { return it.picture() }
        stop()
        val scale = minOf(1f, EDGE.toFloat() / maxOf(screen.first, screen.second))
        val width = (screen.first * scale).toInt() / 2 * 2
        val height = (screen.second * scale).toInt() / 2 * 2
        val s = Shown(by, screen, width, height)
        shown = s
        scope.launch(Dispatchers.IO) {
            if (runCatching { by.mirror(s.surface, width, height) }.getOrDefault(false)) return@launch
            synchronized(this@Mirror) {
                refusedBy = by
                if (shown === s) stop()
            }
        }
        return null
    }

    @Synchronized
    private fun stop() {
        val s = shown ?: return
        shown = null
        runCatching { s.by.unmirror() }
        s.close()
    }

    companion object {
        const val EDGE = 1568
        private const val IMAGES = 3
        private const val IDLE_MS = 8_000L
    }
}
