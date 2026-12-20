package dev.omalauncher.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlin.math.abs

class CameraFeed(
    private val context: Context,
    private val feed: VideoFeed,
) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var rotation = 0

    val allowed get() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun previewSize(front: Boolean): Size? = runCatching { pick(front)?.second }.getOrNull()

    @SuppressLint("MissingPermission")
    fun start(
        texture: SurfaceTexture,
        front: Boolean,
    ) {
        stop()
        if (!allowed) return
        val manager = context.getSystemService(CameraManager::class.java) ?: return
        val (id, preview, analysis) = runCatching { pick(front) }.getOrNull()?.let { Triple(it.first, it.second, it.third) } ?: return
        rotation = runCatching { manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0 }.getOrDefault(0)
        val t = HandlerThread("video-camera").apply { start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        texture.setDefaultBufferSize(preview.width, preview.height)
        val surface = Surface(texture)
        previewSurface = surface
        val r = ImageReader.newInstance(analysis.width, analysis.height, ImageFormat.YUV_420_888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            val image = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (feed.wants()) jpeg(image)?.let { feed.add(it, rotation) }
            } finally {
                image.close()
            }
        }, h)
        runCatching {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    begin(camera, surface, r.surface, h)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (device === camera) device = null
                }

                override fun onError(
                    camera: CameraDevice,
                    error: Int,
                ) {
                    Log.w(TAG, "camera error $error")
                    camera.close()
                    if (device === camera) device = null
                }
            }, h)
        }.onFailure { Log.w(TAG, "couldn't open the camera", it) }
    }

    private fun begin(
        camera: CameraDevice,
        preview: Surface,
        analysis: Surface,
        h: Handler,
    ) {
        val executor = Executor { h.post(it) }
        val outputs = listOf(OutputConfiguration(preview), OutputConfiguration(analysis))
        val config =
            SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(preview)
                            addTarget(analysis)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        }
                        s.setRepeatingRequest(request.build(), null, h)
                    }.onFailure { Log.w(TAG, "couldn't start the camera", it) }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    Log.w(TAG, "the camera didn't take the session")
                }
            })
        runCatching { camera.createCaptureSession(config) }.onFailure { Log.w(TAG, "couldn't make a camera session", it) }
    }

    fun stop() {
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        runCatching { reader?.close() }
        reader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun pick(front: Boolean): Triple<String, Size, Size>? {
        val manager = context.getSystemService(CameraManager::class.java) ?: return null
        val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing } ?: manager.cameraIdList.firstOrNull() ?: return null
        val map = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val preview = closest(map.getOutputSizes(SurfaceTexture::class.java), PREVIEW) ?: return null
        val analysis = closest(map.getOutputSizes(ImageFormat.YUV_420_888), ANALYSIS) ?: return null
        return Triple(id, preview, analysis)
    }

    private fun closest(
        sizes: Array<Size>?,
        want: Size,
    ): Size? {
        val ratio = want.width.toFloat() / want.height
        return sizes
            ?.filter { it.width <= want.width && it.height <= want.height }
            ?.minByOrNull { abs(it.width.toFloat() / it.height - ratio) * 10_000 - it.width * it.height / 1000f }
            ?: sizes?.minByOrNull { it.width * it.height }
    }

    private fun jpeg(image: Image): ByteArray? {
        val w = image.width
        val h = image.height
        val nv21 = ByteArray(w * h * 3 / 2)
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        var o = 0
        for (row in 0 until h) {
            val start = row * y.rowStride
            for (col in 0 until w) nv21[o++] = y.buffer.get(start + col * y.pixelStride)
        }
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                nv21[o++] = v.buffer.get(row * v.rowStride + col * v.pixelStride)
                nv21[o++] = u.buffer.get(row * u.rowStride + col * u.pixelStride)
            }
        }
        val out = ByteArrayOutputStream()
        return if (YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), QUALITY, out)) out.toByteArray() else null
    }

    companion object {
        private const val TAG = "video"
        private const val QUALITY = 70
        private val PREVIEW = Size(1280, 960)
        private val ANALYSIS = Size(640, 480)
    }
}
