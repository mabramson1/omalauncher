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
            val screen = PageScreen(Shell.context(), uid.toInt())
            thread {
                runCatching { stay(owner, uid.toInt(), apk, screen) }
                screen.close()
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
        screen: PageScreen,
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
            screen.close()
            SystemClock.sleep(AGAIN_MS)
        }
    }

    private fun hand(
        owner: String,
        user: Int,
        apk: String,
        screen: PageScreen,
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
private class PageScreen(
    private val context: Context,
    private val owner: Int,
) : IPageHelper.Stub() {
    private var display: VirtualDisplay? = null
    private var size = listOf(0, 0, 0)

    @Volatile private var id: Int? = null

    @Volatile private var wentBack = false

    private val parked = Parked()

    init {
        runCatching {
            Shell.onTasks { what, task, on ->
                val here = id ?: return@onTasks
                if (task != null && on != here) return@onTasks
                when (what) {
                    Shell.Stir.ToFront -> wentBack = false
                    Shell.Stir.ToBack -> {
                        wentBack = runCatching { Shell.countOn(here) == 1 }.getOrDefault(false)
                        return@onTasks
                    }
                    Shell.Stir.Something -> {}
                }
                parked.stirred(SystemClock.uptimeMillis(), task) { runCatching { Shell.lastActiveOn(here) }.getOrDefault(emptyMap()) }?.let(::comeOut)
            }
        }
    }

    private fun comeOut(task: Int) {
        runCatching { Shell.run(listOf("cmd", "activity", "display", "move-stack", "$task", "${Display.DEFAULT_DISPLAY}"), RUN_MS) }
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

    @Synchronized
    override fun show(
        surface: Surface,
        width: Int,
        height: Int,
        dpi: Int,
        rate: Float,
    ): String {
        val wanted = listOf(width, height, dpi)
        parked.outAgain()
        wentBack = false
        display?.let {
            if (size != wanted) it.resize(width, height, dpi)
            size = wanted
            it.surface = surface
            return "${it.display.displayId}"
        }
        val (made, how) = Shell.onMain { Shell.display(context, "omalauncher-page", surface, width, height, dpi, KINDS, rate) }
        display = made
        size = wanted
        id = made.display.displayId
        return "${made.display.displayId} $how ${Shell.keyboard(made.display.displayId, Shell.Keyboard.OnThatDisplay)}"
    }

    @Synchronized
    override fun hide(loaded: Boolean) {
        display?.surface = null
        id?.let { here -> parked.away(SystemClock.uptimeMillis(), runCatching { Shell.lastActiveOn(here) }.getOrDefault(emptyMap()), loaded) }
    }

    @Synchronized
    override fun close() {
        id = null
        display?.release()
        display = null
    }

    override fun run(words: Array<String>): String = Shell.run(words.toList(), RUN_MS, noLonger = true).decodeToString()

    override fun touch(event: MotionEvent) {
        id?.let { Shell.send(event, it) }
    }

    override fun key(code: Int) {
        id?.let { Shell.press(code, 0, it, wait = false) }
    }

    override fun focus(display: Int) {
        runCatching { Shell.focus(display) }
    }

    override fun typing(): Boolean = id?.let { showsKeyboard(Shell.dump("input_method"), it) } ?: false

    override fun empty(): Boolean = id?.let { here -> runCatching { wentBack || !Shell.showsAny(here) }.getOrDefault(false) } ?: false

    override fun end() {
        close()
        exitProcess(0)
    }

    private companion object {
        const val RUN_MS = 10_000L
        val PLAIN = listOf("PUBLIC", "OWN_CONTENT_ONLY", "SUPPORTS_TOUCH", "ROTATES_WITH_CONTENT", "DESTROY_CONTENT_ON_REMOVAL")
        val TRUSTED = PLAIN + listOf("TRUSTED", "TOUCH_FEEDBACK_DISABLED")
        val KINDS = listOf(Shell.Kind("own-focus", TRUSTED + "OWN_FOCUS"), Shell.Kind("trusted", TRUSTED), Shell.Kind("plain", PLAIN))
    }
}
