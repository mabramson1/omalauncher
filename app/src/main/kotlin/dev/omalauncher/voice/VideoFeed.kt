package dev.omalauncher.voice

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class VideoFeed(
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    enum class Source { Camera, Screen }

    class Frame(
        val at: Long,
        val jpeg: ByteArray,
        val rotation: Int,
    )

    var live by mutableStateOf(false)

    var source by mutableStateOf(Source.Camera)

    var front by mutableStateOf(false)

    var frames by mutableIntStateOf(0)
        private set

    private val kept = ArrayDeque<Frame>()

    @Synchronized
    fun add(
        jpeg: ByteArray,
        rotation: Int = 0,
    ) {
        val t = now()
        if (kept.lastOrNull()?.let { t - it.at < STEP_MS } == true) return
        kept.addLast(Frame(t, jpeg, rotation))
        while (kept.isNotEmpty() && t - kept.first().at > KEEP_MS) kept.removeFirst()
        frames = kept.size
    }

    @Synchronized
    fun wants(): Boolean = kept.lastOrNull()?.let { now() - it.at >= STEP_MS } ?: true

    @Synchronized
    fun clear() {
        kept.clear()
        frames = 0
    }

    @Synchronized
    fun recent(): List<Frame> {
        val t = now()
        val within = kept.filter { t - it.at <= SHEET_MS }
        if (within.size <= SHEET_FRAMES) return within
        val step = (within.size - 1).toDouble() / (SHEET_FRAMES - 1)
        return (0 until SHEET_FRAMES).map { within[(it * step).roundToInt()] }.distinct()
    }

    fun ageOf(frame: Frame) = now() - frame.at

    companion object {
        const val KEEP_MS = 15_000L
        const val SHEET_MS = 10_000L
        const val STEP_MS = 500L
        const val SHEET_FRAMES = 6
    }
}

object VideoSheet {
    private const val CELL = 640
    private const val GAP = 6
    private const val QUALITY = 80

    fun write(
        frames: List<VideoFeed.Frame>,
        ages: List<Long>,
        to: File,
    ): File? {
        if (frames.isEmpty()) return null
        val bitmaps = frames.mapNotNull { decode(it) }
        if (bitmaps.isEmpty()) return null
        val first = bitmaps.first()
        val scale = CELL.toFloat() / max(first.width, first.height)
        val cw = (first.width * scale).roundToInt()
        val ch = (first.height * scale).roundToInt()
        val cols = if (bitmaps.size <= 2) bitmaps.size else if (cw >= ch) 2 else 3
        val rows = (bitmaps.size + cols - 1) / cols
        val sheet = Bitmap.createBitmap(cols * cw + (cols - 1) * GAP, rows * ch + (rows - 1) * GAP, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.BLACK)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = ch / 14f
        }
        val shade = Paint().apply { color = Color.argb(170, 0, 0, 0) }
        for ((i, b) in bitmaps.withIndex()) {
            val x = (i % cols) * (cw + GAP)
            val y = (i / cols) * (ch + GAP)
            canvas.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(x.toFloat(), y.toFloat(), (x + cw).toFloat(), (y + ch).toFloat()), null)
            val text = ages.getOrNull(i)?.let { if (it < 300) "now" else String.format(Locale.US, "-%.1fs", it / 1000f) } ?: ""
            val w = label.measureText(text)
            canvas.drawRect(x.toFloat(), y.toFloat(), x + w + label.textSize, y + label.textSize * 1.5f, shade)
            canvas.drawText(text, x + label.textSize / 2, y + label.textSize * 1.15f, label)
            b.recycle()
        }
        return runCatching {
            to.parentFile?.mkdirs()
            to.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            sheet.recycle()
            to
        }.getOrNull()
    }

    private fun decode(frame: VideoFeed.Frame): Bitmap? {
        val bitmap = BitmapFactory.decodeByteArray(frame.jpeg, 0, frame.jpeg.size) ?: return null
        if (frame.rotation % 360 == 0) return bitmap
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(frame.rotation.toFloat()) }, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }
}
