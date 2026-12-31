package dev.omalauncher.ui.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.MotionEvent
import android.view.TextureView
import androidx.annotation.RequiresApi
import dev.omalauncher.page.LiveScreen

@SuppressLint("ViewConstructor")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal open class LiveView(
    context: Context,
    private val screen: LiveScreen,
) : TextureView(context),
    TextureView.SurfaceTextureListener {
    var inert = false

    private var look: FloatArray? = null

    fun paint(matrix: FloatArray?) {
        if (matrix.contentEquals(look)) return
        look = matrix
        setLayerPaint(matrix?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
    }

    init {
        surfaceTextureListener = this
        setSurfaceTexture(screen.texture)
    }

    private val camera: (Int) -> Bitmap? = ::picture

    private fun picture(longest: Int): Bitmap? {
        if (!isAttachedToWindow || width <= 0 || height <= 0) return null
        val by = minOf(1f, longest.toFloat() / maxOf(width, height))
        return getBitmap((width * by).toInt().coerceAtLeast(1), (height * by).toInt().coerceAtLeast(1))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        screen.camera = camera
    }

    override fun onDetachedFromWindow() {
        if (screen.camera === camera) screen.camera = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        screen.sized(w, h)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = !inert && super.dispatchTouchEvent(event)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        forward(event)
        return true
    }

    protected fun forward(
        event: MotionEvent,
        action: Int = event.action,
    ) {
        val count = event.pointerCount
        val fingers = Array(count) { i -> MotionEvent.PointerProperties().also { event.getPointerProperties(i, it) } }
        val places = Array(count) { i -> MotionEvent.PointerCoords().also { event.getPointerCoords(i, it) } }
        val plain = MotionEvent.obtain(event.downTime, event.eventTime, action, count, fingers, places, event.metaState, event.buttonState, 1f, 1f, 0, 0, event.source, 0)
        screen.touch(plain)
        plain.recycle()
    }

    override fun onSurfaceTextureAvailable(
        made: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        if (made !== screen.texture) setSurfaceTexture(screen.texture)
        screen.sized(width, height)
    }

    override fun onSurfaceTextureSizeChanged(
        texture: SurfaceTexture,
        width: Int,
        height: Int,
    ) = screen.sized(width, height)

    override fun onSurfaceTextureDestroyed(gone: SurfaceTexture): Boolean = gone !== screen.texture

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = screen.drawn()
}
