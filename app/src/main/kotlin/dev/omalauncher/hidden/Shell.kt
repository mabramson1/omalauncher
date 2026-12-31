package dev.omalauncher.hidden

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Application
import android.app.Instrumentation
import android.app.TaskInfo
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.display.VirtualDisplayConfig
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.Display
import android.view.Surface
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object Shell {
    const val NAME = "com.android.shell"

    enum class Keyboard(
        val policy: Int,
    ) {
        OnThatDisplay(0),
        OnThePhones(1),
        Hidden(2),
    }

    class Kind(
        val name: String,
        val flags: List<String>,
    )

    val identity: AttributionSource get() = AttributionSource.Builder(Process.SHELL_UID).setPackageName(NAME).build()

    private val inputs by lazy {
        val holder = runCatching { Class.forName("android.hardware.input.InputManagerGlobal") }.getOrElse { Class.forName("android.hardware.input.InputManager") }
        val it = holder.getMethod("getInstance").invoke(null)!!
        it to holder.getMethod("injectInputEvent", InputEvent::class.java, Int::class.java)
    }

    private val setDisplay by lazy { InputEvent::class.java.getMethod("setDisplayId", Int::class.java) }

    fun send(
        event: InputEvent,
        display: Int,
        wait: Boolean = false,
    ): Boolean {
        setDisplay.invoke(event, display)
        val (manager, inject) = inputs
        return inject.invoke(manager, event, if (wait) WAIT_FINISHED else NO_WAIT) == true
    }

    fun press(
        code: Int,
        meta: Int,
        display: Int,
        wait: Boolean = true,
    ): Boolean {
        val at = SystemClock.uptimeMillis()

        fun event(action: Int) = KeyEvent(at, SystemClock.uptimeMillis(), action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        return send(event(KeyEvent.ACTION_DOWN), display, wait) && send(event(KeyEvent.ACTION_UP), display, wait)
    }

    fun run(
        words: List<String>,
        waitMs: Long,
        noLonger: Boolean = false,
    ): ByteArray {
        val process = ProcessBuilder(words).redirectErrorStream(true).start()
        process.outputStream.close()
        if (noLonger) thread(isDaemon = true) { if (!process.waitFor(waitMs, TimeUnit.MILLISECONDS)) process.destroyForcibly() }
        val said = ByteArrayOutputStream()
        try {
            process.inputStream.copyTo(said)
        } catch (e: IOException) {
            if (!noLonger) throw e
        }
        process.waitFor(waitMs, TimeUnit.MILLISECONDS)
        return said.toByteArray()
    }

    fun display(
        context: Context,
        name: String,
        surface: Surface?,
        width: Int,
        height: Int,
        dpi: Int,
        kinds: List<Kind>,
        rate: Float = 0f,
    ): Pair<VirtualDisplay, String> {
        val displays = DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(context)
        val refused = ArrayList<String>()
        for (kind in kinds) {
            try {
                val fast = if (rate > 0f) runCatching { faster(displays, name, surface, width, height, dpi, bits(kind.flags), rate) }.getOrNull() else null
                val made = fast ?: displays.createVirtualDisplay(name, width, height, dpi, surface, bits(kind.flags))
                return made to (listOf(kind.name) + refused + listOfNotNull(fast?.let { "${rate.toInt()}Hz" })).joinToString(";")
            } catch (e: Exception) {
                refused += "not-${kind.name}:${(e.cause ?: e).message.orEmpty().take(120).replace(' ', '_')}"
            }
        }
        throw IllegalStateException("no hidden screen: $refused")
    }

    private fun faster(
        displays: DisplayManager,
        name: String,
        surface: Surface?,
        width: Int,
        height: Int,
        dpi: Int,
        flags: Int,
        rate: Float,
    ): VirtualDisplay? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val builder = VirtualDisplayConfig.Builder(name, width, height, dpi).setFlags(flags).setRequestedRefreshRate(rate)
        if (surface != null) builder.setSurface(surface)
        return displays.createVirtualDisplay(builder.build())
    }

    fun mirror(
        name: String,
        surface: Surface,
        width: Int,
        height: Int,
    ): VirtualDisplay {
        val int = Int::class.java
        return DisplayManager::class.java.getMethod("createVirtualDisplay", String::class.java, int, int, int, Surface::class.java).invoke(null, name, width, height, Display.DEFAULT_DISPLAY, surface) as VirtualDisplay
    }

    fun <T> onMain(work: () -> T): T = FutureTask(work).also { Handler(Looper.getMainLooper()).post(it) }.get(MAIN_MS, TimeUnit.MILLISECONDS)

    private fun bits(names: List<String>): Int =
        names.fold(0) { bits, name -> bits or (runCatching { DisplayManager::class.java.getDeclaredField("VIRTUAL_DISPLAY_FLAG_$name").apply { isAccessible = true }.getInt(null) }.getOrDefault(0)) }

    private fun service(name: String) = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name) as IBinder

    private val taskType by lazy { Class.forName("android.app.IActivityTaskManager") }

    private val tasks by lazy { Class.forName("android.app.IActivityTaskManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, service("activity_task")) }

    fun focus(display: Int) {
        taskType.getMethod("focusTopTask", Int::class.java).invoke(tasks, display)
    }

    private val displayOf by lazy { TaskInfo::class.java.getField("displayId") }

    private val activeAt by lazy { TaskInfo::class.java.getField("lastActiveTime") }

    private val showing by lazy { listOf("isVisibleRequested", "isVisible").mapNotNull { runCatching { TaskInfo::class.java.getField(it) }.getOrNull() }.ifEmpty { error("tasks don't say whether they show") } }

    fun countOn(display: Int): Int = tasksOn(display).size

    fun showsAny(display: Int): Boolean = tasksOn(display).any { task -> showing.any { it.getBoolean(task) } }

    fun lastActiveOn(display: Int): Map<Int, Long> = tasksOn(display).associate { it.taskId to activeAt.getLong(it) }

    private fun tasksOn(display: Int): List<ActivityManager.RunningTaskInfo> {
        val every = taskType.getMethod("getTasks", Int::class.java, Boolean::class.java, Boolean::class.java, Int::class.java).invoke(tasks, MOST_TASKS, false, false, display) as List<*>
        return every.filterIsInstance<ActivityManager.RunningTaskInfo>().filter { displayOf.getInt(it) == display }
    }

    enum class Stir { ToFront, ToBack, Something }

    fun onTasks(changed: (what: Stir, task: Int?, display: Int?) -> Unit) {
        val listener = Class.forName(TASK_LISTENER)
        val stub = Class.forName("$TASK_LISTENER\$Stub")

        fun code(name: String) = runCatching { stub.getDeclaredField("TRANSACTION_$name").apply { isAccessible = true }.getInt(null) }.getOrNull()
        val told = listOf("onTaskMovedToFront" to Stir.ToFront, "onActivityRestartAttempt" to Stir.ToFront, "onTaskMovedToBack" to Stir.ToBack).mapNotNull { (name, what) -> code(name)?.let { it to what } }.toMap()
        val any = code("onTaskStackChanged")
        val ears =
            object : Binder() {
                override fun onTransact(
                    code: Int,
                    data: Parcel,
                    reply: Parcel?,
                    flags: Int,
                ): Boolean {
                    val what = told[code]
                    if (what != null) {
                        data.enforceInterface(TASK_LISTENER)
                        data.readTypedObject(ActivityManager.RunningTaskInfo.CREATOR)?.let { changed(what, it.taskId, displayOf.getInt(it)) }
                    } else if (code == any) {
                        changed(Stir.Something, null, null)
                    }
                    return true
                }
            }
        taskType.getMethod("registerTaskStackListener", listener).invoke(tasks, stub.getMethod("asInterface", IBinder::class.java).invoke(null, ears))
    }

    fun dump(name: String): String {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val said = FutureTask { ParcelFileDescriptor.AutoCloseInputStream(read).use { it.readBytes().decodeToString() } }
        thread { said.run() }
        write.use { service(name).dump(it.fileDescriptor, emptyArray()) }
        return said.get(MAIN_MS, TimeUnit.MILLISECONDS)
    }

    fun keyboard(
        display: Int,
        keyboard: Keyboard,
    ): String =
        runCatching {
            val windows = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, service("window"))
            Class.forName("android.view.IWindowManager").getMethod("setDisplayImePolicy", Int::class.java, Int::class.java).invoke(windows, display, keyboard.policy)
            "keyboard-${keyboard.name.lowercase()}"
        }.getOrElse { "keyboard-${(it.cause ?: it).javaClass.simpleName}" }

    fun context(): Context {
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
            bind.getDeclaredField("appInfo").apply { isAccessible = true }.set(data, ApplicationInfo().apply { packageName = NAME })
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
        override fun getPackageName() = NAME

        override fun getOpPackageName() = NAME

        override fun getAttributionSource(): AttributionSource = identity

        override fun getApplicationContext(): Context = this

        override fun createPackageContext(
            packageName: String?,
            flags: Int,
        ): Context = this
    }

    private const val TASK_LISTENER = "android.app.ITaskStackListener"
    private const val MOST_TASKS = 50
    private const val MAIN_MS = 10_000L
    private const val NO_WAIT = 0
    private const val WAIT_FINISHED = 2
}
