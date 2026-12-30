package dev.omalauncher.hidden

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.RequiresApi
import dev.omalauncher.linux.ScreenApp
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView
import dev.omalauncher.system.Elsewhere
import dev.omalauncher.system.ScreenAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class Place(
    private val helper: HiddenHelper,
    override val id: Int,
    override val width: Int,
    override val height: Int,
    private val taken: suspend (String) -> String?,
    private val note: (String) -> Unit,
) : Elsewhere {
    override val alive get() = helper.alive

    override fun picture(edge: Int): Bitmap? = helper.shot(edge)

    override suspend fun start(
        intent: Intent,
        pkg: String?,
    ): String? {
        if (pkg != null) taken(pkg)?.let { return it }
        val said = withContext(Dispatchers.IO) { helper.run("am", "start", "-W", "--display", "$id", intent.toUri(Intent.URI_INTENT_SCHEME)) }
        said.lines().filter { "Warning" in it || "Error" in it }.forEach { note("am start: ${it.trim().take(MAX_SAID)}") }
        return said.lines().firstOrNull { "Error" in it || "Exception" in it }?.take(MAX_SAID)
    }

    override fun press(
        code: Int,
        meta: Int,
    ): Boolean = helper.key(code, meta)

    override fun write(text: String): Boolean = helper.write(text)

    override fun touch(fingers: List<List<Float>>): Boolean = helper.touch(fingers)

    suspend fun awake(): Boolean = withContext(Dispatchers.IO) { helper.awake() }

    suspend fun top(): String? = withContext(Dispatchers.IO) { topApp(helper.run("am", "stack", "list"), id) }

    suspend fun move(
        pkg: String,
        to: Int,
    ): Boolean =
        withContext(Dispatchers.IO) {
            if (!PACKAGE.matches(pkg)) return@withContext false
            val tasks = helper.run("dumpsys", "activity", "activities")
            val task = Regex("ActivityRecord\\{\\S+ \\S+ " + Regex.escape(pkg) + """/\S+ t(\d+)""").find(tasks)?.groupValues?.get(1) ?: return@withContext false
            "Exception" !in helper.run("am", "display", "move-stack", task, "$to")
        }

    private companion object {
        const val MAX_SAID = 200
        val PACKAGE = Regex("[A-Za-z0-9_.]+")
    }
}

private fun rootsOn(
    tasks: String,
    display: Int,
) = tasks.split("RootTask id=").filter { "displayId=$display " in it.lineSequence().first() + " " }

internal fun topApp(
    tasks: String,
    display: Int,
): String? = rootsOn(tasks, display).firstNotNullOfOrNull { SHOWN.find(it)?.groupValues?.get(1) }

internal fun tasksOn(
    tasks: String,
    display: Int,
): List<Pair<Int, String>> = rootsOn(tasks, display).flatMap { root -> TASK.findAll(root).map { it.groupValues[1].toInt() to it.groupValues[2] } }

private val TASK = Regex("""taskId=(\d+): ([^/\s]+)/""")

private val SHOWN = Regex("""visible=true topActivity=ComponentInfo\{([^/}]+)/""")

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class OnHidden(
    private val access: ScreenAccess,
    private val place: Place,
    private val apps: () -> List<String>,
) : ScreenControl by access {
    @Volatile private var unlisted: ScreenApp? = null

    override suspend fun read(): ScreenView? {
        look()
        unlisted?.let { return ScreenView(it, place.width, place.height, keyboard = false, nodes = emptyList(), unread = true) }
        return if (access.reader.showsApp()) access.read() else empty()
    }

    override suspend fun open(target: String): String? = access.open(target).also { look() }

    override fun front(): ScreenApp? = unlisted ?: access.front()

    override fun appAt(
        x: Int,
        y: Int,
    ): ScreenApp? = unlisted ?: access.appAt(x, y)

    override suspend fun inputApp(): ScreenApp? = unlisted ?: access.inputApp()

    override fun scrollApp(id: Int?): ScreenApp? = unlisted ?: access.scrollApp(id)

    private suspend fun look() {
        place.awake()
        unlisted = if (access.asleep()) place.top()?.takeIf { it != access.front()?.pkg }?.let { access.reader.app(it) } else null
    }

    private companion object {
        const val APPS_A_LINE = 6
    }

    private fun empty(): ScreenView {
        val (width, height) = place.width to place.height
        val said = listOf("Nothing is open on this screen yet", "Start with open <app or link>") + apps().chunked(APPS_A_LINE).map { "Apps: " + it.joinToString(", ") }
        return ScreenView(ScreenApp("", "Empty screen"), width, height, keyboard = false, nodes = said.map { ScreenNode("TextView", it, "", "", listOf(0, 0, width, height)) })
    }
}
