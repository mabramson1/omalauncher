package dev.omalauncher.hidden

import android.annotation.SuppressLint
import android.app.Application
import android.app.Instrumentation
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.PrintStream
import kotlin.concurrent.thread
import kotlin.system.exitProcess

@SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object ShellScreen {
    const val READY = 'R'.code
    const val PICTURE = 'P'.code
    const val NOTHING = 'N'.code
    const val FAILED = 'F'.code

    val MAGIC = "\u0001omaS".toByteArray()

    private val answers = DataOutputStream(FileOutputStream(FileDescriptor.out))

    private var last: Bitmap? = null

    @JvmStatic
    fun main(args: Array<String>) {
        val quiet = PrintStream(OutputStream.nullOutputStream())
        System.setOut(quiet)
        System.setErr(quiet)
        try {
            Looper.prepareMainLooper()
            val (width, height, dpi) = args.map(String::toInt)
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, IMAGES)
            val (display, how) = made(shell(), reader, width, height, dpi)
            answer(READY, "${display.display.displayId} $how ${keyboardStaysAway(display.display.displayId)}".toByteArray())
            thread {
                try {
                    serve(reader)
                } catch (e: Throwable) {
                    answer(FAILED, e.stackTraceToString().toByteArray())
                }
                display.release()
                exitProcess(0)
            }
            Looper.loop()
        } catch (e: Throwable) {
            answer(FAILED, e.stackTraceToString().toByteArray())
            exitProcess(1)
        }
    }

    private fun serve(reader: ImageReader) {
        while (true) {
            when (readlnOrNull() ?: return) {
                "shot" -> {
                    reader.acquireLatestImage()?.use { last = bitmap(it) }
                    val shown = last
                    if (shown == null) answer(NOTHING) else answer(PICTURE, ByteArrayOutputStream().also { shown.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray())
                }

                "quit" -> return
            }
        }
    }

    private fun answer(
        type: Int,
        payload: ByteArray = ByteArray(0),
    ) {
        answers.write(MAGIC)
        answers.writeByte(type)
        answers.writeInt(payload.size)
        answers.write(payload)
        answers.flush()
    }

    private fun bitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(plane.buffer)
        return if (wide.width == image.width) wide else Bitmap.createBitmap(wide, 0, 0, image.width, image.height)
    }

    private fun made(
        context: Context,
        reader: ImageReader,
        width: Int,
        height: Int,
        dpi: Int,
    ): Pair<VirtualDisplay, String> {
        val displays = DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(context)
        val refused = ArrayList<String>()
        for ((name, flags) in KINDS) {
            try {
                return displays.createVirtualDisplay("omalauncher-hidden", width, height, dpi, reader.surface, bits(flags)) to (listOf(name) + refused).joinToString(";")
            } catch (e: Exception) {
                refused += "not-$name:${(e.cause ?: e).message.orEmpty().take(120).replace(' ', '_')}"
            }
        }
        throw IllegalStateException("no hidden screen: $refused")
    }

    private fun bits(names: List<String>): Int =
        names.fold(0) { bits, name -> bits or (runCatching { DisplayManager::class.java.getDeclaredField("VIRTUAL_DISPLAY_FLAG_$name").apply { isAccessible = true }.getInt(null) }.getOrDefault(0)) }

    private fun keyboardStaysAway(display: Int): String =
        runCatching {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "window") as IBinder
            val windows = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            Class.forName("android.view.IWindowManager").getMethod("setDisplayImePolicy", Int::class.java, Int::class.java).invoke(windows, display, IME_HIDDEN)
            "keyboard-hidden"
        }.getOrElse { "keyboard-${(it.cause ?: it).javaClass.simpleName}" }

    private fun shell(): Context {
        val threads = Class.forName("android.app.ActivityThread")
        val self = threads.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        threads.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }.set(null, self)
        threads.getDeclaredField("mSystemThread").apply { isAccessible = true }.setBoolean(self, true)
        runCatching {
            val controller = Class.forName("android.app.ConfigurationController").getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal")).apply { isAccessible = true }.newInstance(self)
            threads.getDeclaredField("mConfigurationController").apply { isAccessible = true }.set(self, controller)
        }
        runCatching {
            val bind = Class.forName("android.app.ActivityThread\$AppBindData")
            val data = bind.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            bind.getDeclaredField("appInfo").apply { isAccessible = true }.set(data, ApplicationInfo().apply { packageName = SHELL })
            threads.getDeclaredField("mBoundApplication").apply { isAccessible = true }.set(self, data)
        }
        val context = AsShell(threads.getDeclaredMethod("getSystemContext").invoke(self) as Context)
        runCatching {
            threads.getDeclaredField("mInitialApplication").apply { isAccessible = true }.set(self, Instrumentation.newApplication(Application::class.java, context))
        }
        return context
    }

    private class AsShell(
        base: Context,
    ) : ContextWrapper(base) {
        override fun getPackageName() = SHELL

        override fun getOpPackageName() = SHELL

        override fun getAttributionSource(): AttributionSource = AttributionSource.Builder(Process.SHELL_UID).setPackageName(SHELL).build()

        override fun getApplicationContext(): Context = this

        override fun createPackageContext(
            packageName: String?,
            flags: Int,
        ): Context = this
    }

    private const val SHELL = "com.android.shell"
    private const val IMAGES = 3
    private const val QUALITY = 80
    private const val IME_HIDDEN = 2

    private val PLAIN = listOf("PUBLIC", "OWN_CONTENT_ONLY", "SUPPORTS_TOUCH", "ROTATES_WITH_CONTENT", "DESTROY_CONTENT_ON_REMOVAL")
    private val TRUSTED = PLAIN + listOf("TRUSTED", "OWN_DISPLAY_GROUP", "ALWAYS_UNLOCKED", "TOUCH_FEEDBACK_DISABLED")
    private val FOCUSED = TRUSTED + listOf("OWN_FOCUS", "DEVICE_DISPLAY_GROUP")
    private val KINDS = listOf("own-focus" to FOCUSED + "STEAL_TOP_FOCUS_DISABLED", "focused" to FOCUSED, "trusted" to TRUSTED, "plain" to PLAIN)
}
