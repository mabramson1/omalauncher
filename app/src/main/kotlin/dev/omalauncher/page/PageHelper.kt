package dev.omalauncher.page

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.RequiresApi
import dev.omalauncher.hidden.Shell
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.PrintStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.system.exitProcess

@SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object PageHelper {
    const val HELLO = "\u0001oma-page"

    fun command(
        apk: String,
        owner: String,
        uid: Int,
    ) = "trap '' HUP; CLASSPATH=$apk exec app_process / ${PageHelper::class.java.name} $owner $uid $apk"

    @JvmStatic
    fun main(args: Array<String>) {
        val out = PrintStream(FileOutputStream(FileDescriptor.out))
        val quiet = PrintStream(OutputStream.nullOutputStream())
        System.setOut(quiet)
        System.setErr(quiet)
        try {
            val (owner, uid, apk) = args
            Looper.prepareMainLooper()
            val screen = PageScreens(Shell.context(), uid.toInt())
            thread {
                runCatching { stay(owner, uid.toInt(), apk, screen) }
                screen.closeAll()
                exitProcess(0)
            }
            out.println(HELLO)
            out.flush()
            Looper.loop()
        } catch (e: Throwable) {
            out.println(e.stackTraceToString())
            out.flush()
            exitProcess(1)
        }
    }

    private fun stay(
        owner: String,
        uid: Int,
        apk: String,
        screen: PageScreens,
    ) {
        var missed = 0
        while (missed < MOST_MISSED) {
            val app = runCatching { hand(owner, uid / UIDS_A_USER, apk, screen) }.getOrNull()
            if (app == null) {
                missed++
                SystemClock.sleep(AGAIN_MS)
                continue
            }
            missed = 0
            val now = app.getString(PageProvider.APK)
            if (now != null && now != apk) {
                ProcessBuilder("sh", "-c", command(now, owner, uid)).redirectErrorStream(true).start()
                return
            }
            val gone = CountDownLatch(1)
            val alive = app.getBinder(PageProvider.APP)
            if (alive != null && runCatching { alive.linkToDeath({ gone.countDown() }, 0) }.isSuccess) gone.await()
            screen.closeAll()
            SystemClock.sleep(AGAIN_MS)
        }
    }

    private fun hand(
        owner: String,
        user: Int,
        apk: String,
        screen: PageScreens,
    ): Bundle? {
        val activities = Class.forName("android.app.IActivityManager")
        val manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
        val name = owner + PageProvider.SUFFIX
        val token = Binder()
        val holder = activities.getMethod("getContentProviderExternal", String::class.java, INT, IBinder::class.java, String::class.java).invoke(manager, name, user, token, "omalauncher") ?: return null
        try {
            val provider = holder.javaClass.getField("provider").get(holder) ?: return null
            val said =
                Bundle().apply {
                    putBinder(PageProvider.HELPER, screen)
                    putString(PageProvider.APK, apk)
                }
            return Class
                .forName("android.content.IContentProvider")
                .getMethod("call", AttributionSource::class.java, String::class.java, String::class.java, String::class.java, Bundle::class.java)
                .invoke(provider, Shell.identity, name, PageProvider.HAND, null, said) as? Bundle
        } finally {
            runCatching { activities.getMethod("removeContentProviderExternalAsUser", String::class.java, IBinder::class.java, INT).invoke(manager, name, token, user) }
        }
    }

    private val INT: Class<Int> = Int::class.javaPrimitiveType!!
    private const val UIDS_A_USER = 100_000
    private const val MOST_MISSED = 10
    private const val AGAIN_MS = 1_500L
}

internal fun showsKeyboard(
    dump: String,
    display: Int,
): Boolean = "mInputShown=true" in dump && "mCurTokenDisplayId=$display" in dump.lineSequence().map(String::trim)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class PageScreens(
    private val context: Context,
    private val owner: Int,
) : IPageHelper.Stub() {
    private val screens = ConcurrentHashMap<Int, PageScreen>()

    init {
        runCatching { Shell.onTasks { what, task, on -> screens.values.forEach { it.stirred(what, task, on) } } }
    }

    override fun onTransact(
        code: Int,
        data: Parcel,
        reply: Parcel?,
        flags: Int,
    ): Boolean {
        if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION && Binder.getCallingUid() != owner) throw SecurityException("not ${Binder.getCallingUid()}'s")
        return super.onTransact(code, data, reply, flags)
    }

    override fun show(
        place: Int,
        surface: Surface,
        width: Int,
        height: Int,
        dpi: Int,
        rate: Float,
        keyboardInside: Boolean,
    ): String = screens.computeIfAbsent(place) { PageScreen(context, "omalauncher-page-$place") }.show(surface, width, height, dpi, rate, keyboardInside)

    override fun hide(
        place: Int,
        loaded: Boolean,
    ) {
        screens[place]?.hide(loaded)
    }

    override fun close(place: Int) {
        screens.remove(place)?.close()
    }

    fun closeAll() {
        unmirror()
        screens.keys.toList().forEach(::close)
    }

    override fun run(words: Array<String>): String = runFor(words, RUN_MS)

    override fun runFor(
        words: Array<String>,
        ms: Long,
    ): String = Shell.run(words.toList(), ms, noLonger = true).decodeToString()

    override fun touch(
        place: Int,
        event: MotionEvent,
    ) {
        screens[place]?.id?.let { Shell.send(event, it) }
    }

    override fun key(
        place: Int,
        code: Int,
    ) {
        screens[place]?.id?.let { Shell.press(code, 0, it, wait = false) }
    }

    override fun focus(display: Int) {
        runCatching { Shell.focus(display) }
    }

    override fun typing(place: Int): Boolean = screens[place]?.typing() ?: false

    override fun empty(place: Int): Boolean = screens[place]?.empty() ?: false

    private var mirror: VirtualDisplay? = null

    @Synchronized
    override fun mirror(
        surface: Surface,
        width: Int,
        height: Int,
    ): Boolean {
        mirror?.release()
        mirror = runCatching { Shell.onMain { Shell.mirror("omalauncher-look", surface, width, height) } }.getOrNull()
        return mirror != null
    }

    @Synchronized
    override fun unmirror() {
        mirror?.release()
        mirror = null
    }

    override fun end() {
        closeAll()
        exitProcess(0)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class PageScreen(
    private val context: Context,
    private val name: String,
) {
    @Volatile private var keyboardInside = false
    private var display: VirtualDisplay? = null
    private var size = listOf(0, 0, 0)

    @Volatile var id: Int? = null
        private set

    @Volatile private var wentBack = false

    private val parked = Parked()

    fun stirred(
        what: Shell.Stir,
        task: Int?,
        on: Int?,
    ) {
        val here = id ?: return
        if (task != null && on != here) return
        when (what) {
            Shell.Stir.ToFront -> wentBack = false
            Shell.Stir.ToBack -> {
                wentBack = runCatching { Shell.countOn(here) == 1 }.getOrDefault(false)
                return
            }
            Shell.Stir.Something -> {}
        }
        parked.stirred(SystemClock.uptimeMillis(), task) { runCatching { Shell.lastActiveOn(here) }.getOrDefault(emptyMap()) }?.let(::comeOut)
    }

    private fun comeOut(task: Int) {
        runCatching { Shell.run(listOf("cmd", "activity", "display", "move-stack", "$task", "${Display.DEFAULT_DISPLAY}"), RUN_MS) }
    }

    @Synchronized
    fun show(
        surface: Surface,
        width: Int,
        height: Int,
        dpi: Int,
        rate: Float,
        inside: Boolean,
    ): String {
        val wanted = listOf(width, height, dpi)
        parked.outAgain()
        wentBack = false
        display?.let {
            if (size != wanted) it.resize(width, height, dpi)
            size = wanted
            it.surface = surface
            if (inside != keyboardInside) keyboardGoes(it.display.displayId, inside)
            return "${it.display.displayId}"
        }
        val (made, how) = Shell.onMain { Shell.display(context, name, surface, width, height, dpi, KINDS, rate) }
        display = made
        size = wanted
        id = made.display.displayId
        return "${made.display.displayId} $how ${keyboardGoes(made.display.displayId, inside)}"
    }

    private fun keyboardGoes(
        on: Int,
        inside: Boolean,
    ): String {
        keyboardInside = inside
        return Shell.keyboard(on, if (inside) Shell.Keyboard.OnThatDisplay else Shell.Keyboard.OnThePhones)
    }

    @Synchronized
    fun hide(loaded: Boolean) {
        display?.surface = null
        id?.let { here -> parked.away(SystemClock.uptimeMillis(), runCatching { Shell.lastActiveOn(here) }.getOrDefault(emptyMap()), loaded) }
    }

    @Synchronized
    fun close() {
        id = null
        display?.release()
        display = null
    }

    fun typing(): Boolean = id?.let { showsKeyboard(Shell.dump("input_method"), if (keyboardInside) it else Display.DEFAULT_DISPLAY) } ?: false

    fun empty(): Boolean = id?.let { here -> runCatching { wentBack || !Shell.showsAny(here) }.getOrDefault(false) } ?: false

    private companion object {
        val PLAIN = listOf("PUBLIC", "OWN_CONTENT_ONLY", "SUPPORTS_TOUCH", "ROTATES_WITH_CONTENT", "DESTROY_CONTENT_ON_REMOVAL")
        val TRUSTED = PLAIN + listOf("TRUSTED", "TOUCH_FEEDBACK_DISABLED")
        val KINDS = listOf(Shell.Kind("own-focus", TRUSTED + "OWN_FOCUS"), Shell.Kind("trusted", TRUSTED), Shell.Kind("plain", PLAIN))
    }
}

private const val RUN_MS = 10_000L
