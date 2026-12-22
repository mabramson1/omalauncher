package dev.omalauncher.skydive

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import dev.omalauncher.linux.Pixels
import dev.omalauncher.linux.ScreenView
import java.io.ByteArrayOutputStream

internal object Painter {
    fun jpeg(
        now: Pixels,
        view: ScreenView?,
        quality: Int,
    ): ByteArray {
        val main = bitmap(now)
        val size = maxOf(main.width, main.height) * TEXT
        val sheet = if (view == null) main else Bitmap.createBitmap(main.width, main.height, Bitmap.Config.ARGB_8888)
        if (view != null) {
            val canvas = Canvas(sheet)
            canvas.drawBitmap(main, 0f, 0f, null)
            if (view.nodes.isEmpty()) ruler(canvas, main.width, main.height, size) else for (t in Frames.tags(view, main.width, main.height, size)) tag(canvas, t.text, t.x, t.y, size)
        }
        val out = ByteArrayOutputStream()
        sheet.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (sheet !== main) sheet.recycle()
        main.recycle()
        return out.toByteArray()
    }

    private fun bitmap(p: Pixels) = Bitmap.createBitmap(p.argb, p.width, p.height, Bitmap.Config.ARGB_8888)

    private fun tag(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
    ) {
        canvas.drawRect(x, y, x + Frames.tagWidth(text, size), y + size * 1.1f, back)
        canvas.drawText(text, x + size * 0.2f, y + size * 0.9f, ink(size))
    }

    private fun ruler(
        canvas: Canvas,
        width: Int,
        height: Int,
        size: Float,
    ) {
        for (tenth in 1..9) {
            val x = width * tenth / 10f
            val y = height * tenth / 10f
            val long = if (tenth % 2 == 0) size else size / 2
            canvas.drawLine(x, 0f, x, long, line)
            canvas.drawLine(0f, y, long, y, line)
            if (tenth % 2 == 0) {
                tag(canvas, "${tenth}0%", x - size, size, size * 0.8f)
                tag(canvas, "${tenth}0%", size, y - size / 2, size * 0.8f)
            }
        }
    }

    private fun ink(size: Float) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.YELLOW
            textSize = size
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

    private val back = Paint().apply { color = Color.argb(190, 0, 0, 0) }

    private val line =
        Paint().apply {
            color = Color.YELLOW
            strokeWidth = 2f
        }

    private const val TEXT = 0.015f
}
