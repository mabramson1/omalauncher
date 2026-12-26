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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

@SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object ShellScreen {
    const val OKAY = 'O'.code
    const val NOTHING = 'N'.code
    const val FAILED = 'F'.code

    const val SCREEN = "screen"
    const val SHOT = "shot"
    const val KEY = "key"
    const val TEXT = "text"
    const val TOUCH = "touch"
    const val RUN = "run"
    const val CLOSE = "close"
    const val AWAKE = "awake"

    const val HELLO = "\u0001oma-hidden "

    private class Shown(
        val display: VirtualDisplay,
        val reader: ImageReader,
    ) {
        val id: Int = display.display.displayId
        val power = runCatching { HiddenPower(display.display, SHELL) }
        var last: Bitmap? = null

        val stays: String
            get() = power.fold({ if (it.canWake) "stays-on" else "stays-on-if-never-off" }, { "sleeps-${(it.cause ?: it).javaClass.simpleName}" })
    }

    @Volatile private var shown: Shown? = null

    private lateinit var context: Context

    private fun <T> onMain(work: () -> T): T = FutureTask(work).also { Handler(Looper.getMainLooper()).post(it) }.get(RUN_MS, TimeUnit.MILLISECONDS)

    @JvmStatic
    fun main(args: Array<String>) {
        val out = PrintStream(FileOutputStream(FileDescriptor.out))
        val quiet = PrintStream(OutputStream.nullOutputStream())
        System.setOut(quiet)
        System.setErr(quiet)
        try {
            Looper.prepareMainLooper()
            context = shell()
            val secret = readln().toByteArray()
            val door = ServerSocket(0, 1, InetAddress.getByName(HERE))
            door.soTimeout = KNOCK_MS
            out.println("$HELLO${door.localPort}")
            out.flush()
            thread {
                runCatching { door.use { knock(it, secret) }.use(::serve) }
                runCatching { close() }
                exitProcess(0)
            }
            Looper.loop()
        } catch (e: Throwable) {
            out.println(e.stackTraceToString())
            out.flush()
            exitProcess(1)
        }
    }

    private fun knock(
        door: ServerSocket,
        secret: ByteArray,
    ): Socket {
        while (true) {
            val who = door.accept()
            who.soTimeout = KNOCK_MS
            val said = runCatching { ByteArray(secret.size).also(DataInputStream(who.inputStream)::readFully) }.getOrNull()
            if (said != null && MessageDigest.isEqual(said, secret)) return who.apply { soTimeout = 0; tcpNoDelay = true }
            runCatching { who.close() }
        }
    }

    private fun serve(app: Socket) {
        val input = DataInputStream(app.inputStream.buffered())
        val output = DataOutputStream(app.outputStream.buffered())
        while (true) {
            val command =
                try {
                    input.readUTF()
                } catch (_: EOFException) {
                    return
                }
            val words = List(input.readInt()) { input.readUTF() }
            val (type, payload) =
                try {
                    val answer = answer(command, words)
                    (if (answer == null) NOTHING else OKAY) to (answer ?: ByteArray(0))
                } catch (e: Throwable) {
                    FAILED to ((e.cause ?: e).toString()).toByteArray()
                }
            output.writeByte(type)
            output.writeInt(payload.size)
            output.write(payload)
            output.flush()
        }
    }

    private fun answer(
        command: String,
        words: List<String>,
    ): ByteArray? {
        if (command in SEEN) awake()
        return when (command) {
            SCREEN -> {
                close()
                val (width, height, dpi) = words.map(String::toInt)
                val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, IMAGES)
                val (display, how) = onMain { made(reader, width, height, dpi) }
                val s = Shown(display, reader).also { shown = it }
                keepOn(s)
                "${s.id} $how ${keyboardStaysAway(s.id)} ${s.stays}".toByteArray()
            }

            AWAKE -> done(awake())
            SHOT -> shot(words[0].toInt(), words[1].toInt())
            KEY -> done(press(words[0].toInt(), words.getOrNull(1)?.toInt() ?: 0))
            TEXT -> done(write(words[0]))
            TOUCH -> done(touch(words))
            RUN -> run(words)
            CLOSE -> done(true).also { close() }
            else -> throw IOException("no command $command")
        }
    }

    private fun awake(): Boolean = runCatching { shown?.power?.getOrNull()?.keepOn() }.getOrNull() == true

    private fun done(it: Boolean) = if (it) ByteArray(0) else null

    private fun keepOn(s: Shown) {
        val power = s.power.getOrNull() ?: return
        thread(isDaemon = true) {
            while (shown === s) {
                runCatching { power.keepOn() }
                SystemClock.sleep(BEAT_MS)
            }
        }
    }

    private fun close() {
        val s = shown ?: return
        shown = null
        s.display.release()
        s.reader.close()
    }

    private fun run(words: List<String>): ByteArray {
        val process = ProcessBuilder(words).redirectErrorStream(true).start()
        process.outputStream.close()
        val said = process.inputStream.readBytes()
        process.waitFor(RUN_MS, TimeUnit.MILLISECONDS)
        return said
    }

    private fun shot(
        edge: Int,
        quality: Int,
    ): ByteArray? {
        val s = shown ?: return null
        s.reader.acquireLatestImage()?.use { s.last = bitmap(it) }
        val whole = s.last ?: return null
        val scale = edge.toFloat() / maxOf(whole.width, whole.height)
        val small = if (scale < 1f) Bitmap.createScaledBitmap(whole, (whole.width * scale).toInt(), (whole.height * scale).toInt(), true) else whole
        return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
    }

    private fun bitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(plane.buffer)
        return if (wide.width == image.width) wide else Bitmap.createBitmap(wide, 0, 0, image.width, image.height)
    }

    private val inputs by lazy {
        val holder = runCatching { Class.forName("android.hardware.input.InputManagerGlobal") }.getOrElse { Class.forName("android.hardware.input.InputManager") }
        val it = holder.getMethod("getInstance").invoke(null)!!
        it to holder.getMethod("injectInputEvent", InputEvent::class.java, Int::class.java)
    }

    private val setDisplay by lazy { InputEvent::class.java.getMethod("setDisplayId", Int::class.java) }

    private fun send(
        event: InputEvent,
        wait: Boolean = false,
    ): Boolean {
        val on = shown?.id ?: return false
        setDisplay.invoke(event, on)
        val (manager, inject) = inputs
        return inject.invoke(manager, event, if (wait) WAIT_FINISHED else NO_WAIT) == true
    }

    private fun press(
        code: Int,
        meta: Int,
    ): Boolean {
        val at = SystemClock.uptimeMillis()

        fun event(action: Int) = KeyEvent(at, SystemClock.uptimeMillis(), action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        return send(event(KeyEvent.ACTION_DOWN), wait = true) && send(event(KeyEvent.ACTION_UP), wait = true)
    }

    private fun write(text: String): Boolean {
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray()) ?: return false
        return events.all { e ->
            val at = SystemClock.uptimeMillis()
            send(KeyEvent(at, at, e.action, e.keyCode, 0, e.metaState, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD), wait = true)
        }
    }

    private class Finger(
        words: List<String>,
    ) {
        private val at = words.map(String::toFloat)
        val end = at.last()

        fun place(ms: Float): Pair<Float, Float> {
            val points = at.chunked(3)
            val next = points.indexOfFirst { it[2] >= ms }
            if (next <= 0) return points[if (next < 0) points.lastIndex else 0].let { it[0] to it[1] }
            val (a, b) = points[next - 1] to points[next]
            val part = (ms - a[2]) / (b[2] - a[2]).coerceAtLeast(1f)
            return a[0] + (b[0] - a[0]) * part to a[1] + (b[1] - a[1]) * part
        }
    }

    private fun touch(fingers: List<String>): Boolean {
        val all = fingers.map { Finger(it.split(' ')) }
        val began = SystemClock.uptimeMillis()

        fun event(
            action: Int,
            ms: Float,
            count: Int,
        ): MotionEvent {
            val properties = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val places =
                Array(count) { i ->
                    MotionEvent.PointerCoords().apply {
                        val (px, py) = all[i].place(ms)
                        x = px
                        y = py
                        pressure = 1f
                        size = 1f
                    }
                }
            return MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, count, properties, places, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        }

        fun sent(event: MotionEvent) = send(event).also { event.recycle() }

        fun second(action: Int) = action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        if (!sent(event(MotionEvent.ACTION_DOWN, 0f, 1))) return false
        if (all.size > 1) sent(event(second(MotionEvent.ACTION_POINTER_DOWN), 0f, 2))
        val end = all.maxOf { it.end }
        while (true) {
            Thread.sleep(MOVE_MS)
            val ms = (SystemClock.uptimeMillis() - began).toFloat()
            if (ms >= end) break
            sent(event(MotionEvent.ACTION_MOVE, ms, all.size))
        }
        sent(event(MotionEvent.ACTION_MOVE, end, all.size))
        if (all.size > 1) sent(event(second(MotionEvent.ACTION_POINTER_UP), end, 2))
        return sent(event(MotionEvent.ACTION_UP, end, 1))
    }

    private fun made(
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

    const val HERE = "127.0.0.1"
    private const val SHELL = "com.android.shell"
    private const val IMAGES = 3
    private const val IME_HIDDEN = 2
    private const val KNOCK_MS = 20_000
    private const val RUN_MS = 10_000L
    private const val BEAT_MS = 4_000L
    private val SEEN = setOf(SHOT, KEY, TEXT, TOUCH)
    private const val MOVE_MS = 8L
    private const val NO_WAIT = 0
    private const val WAIT_FINISHED = 2

    private val PLAIN = listOf("PUBLIC", "OWN_CONTENT_ONLY", "SUPPORTS_TOUCH", "ROTATES_WITH_CONTENT", "DESTROY_CONTENT_ON_REMOVAL")
    private val TRUSTED = PLAIN + listOf("TRUSTED", "OWN_DISPLAY_GROUP", "ALWAYS_UNLOCKED", "TOUCH_FEEDBACK_DISABLED")
    private val FOCUSED = TRUSTED + listOf("OWN_FOCUS", "DEVICE_DISPLAY_GROUP")
    private val KINDS = listOf("own-focus" to FOCUSED + "STEAL_TOP_FOCUS_DISABLED", "focused" to FOCUSED, "trusted" to TRUSTED, "plain" to PLAIN)
}
