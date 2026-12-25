package dev.omalauncher.hidden

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class HiddenEyes(
    private val service: AccessibilityService,
    val on: Int,
) {
    private fun windows(on: Int): List<AccessibilityWindowInfo> = runCatching { service.windowsOnAllDisplays[on] }.getOrNull().orEmpty()

    private fun apps(on: Int) = windows(on).filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

    fun shown(on: Int = this.on): List<String> = apps(on).mapNotNull { it.root?.packageName?.toString() }

    fun keyboardOnYours(): Boolean = windows(Display.DEFAULT_DISPLAY).any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    fun nodes(pkg: String): List<AccessibilityNodeInfo> {
        val found = ArrayList<AccessibilityNodeInfo>()
        val ahead = ArrayDeque(apps(this.on).mapNotNull { it.root }.filter { it.packageName?.toString() == pkg })
        while (ahead.isNotEmpty() && found.size < MOST) {
            val n = ahead.removeFirst()
            found += n
            for (i in 0 until n.childCount) n.getChild(i)?.let(ahead::add)
        }
        return found
    }

    fun texts(pkg: String): Set<String> = nodes(pkg).filter { it.isVisibleToUser }.mapNotNull(::label).toSet()

    private fun pages(pkg: String) = nodes(pkg).filter { it.className?.toString() == WEB_VIEW }

    fun askPagesAgain(pkg: String) = pages(pkg).forEach { it.refresh() }

    fun forget() = service.clearCache()

    fun outline(pkg: String): String {
        val all = nodes(pkg)
        val pages = all.filter { it.className?.toString() == WEB_VIEW }.joinToString { "${it.childCount} children, ${if (it.isVisibleToUser) "visible" else "not visible"}, ${Rect().also(it::getBoundsInScreen).toShortString()}" }
        return "${apps(on).size} windows, ${all.size} nodes, ${all.count { it.isVisibleToUser }} visible, web pages: ${pages.ifEmpty { "none" }}"
    }

    fun label(n: AccessibilityNodeInfo): String? = (n.text ?: n.contentDescription)?.toString()?.trim()?.ifEmpty { null }

    suspend fun tap(n: AccessibilityNodeInfo): Boolean {
        val at = Rect().also(n::getBoundsInScreen)
        return stroke(Path().apply { moveTo(at.exactCenterX(), at.exactCenterY()) }, TAP_MS)
    }

    suspend fun swipeUp(
        width: Int,
        height: Int,
    ): Boolean =
        stroke(
            Path().apply {
                moveTo(width / 2f, height * 0.7f)
                lineTo(width / 2f, height * 0.3f)
            },
            SWIPE_MS,
        )

    private suspend fun stroke(
        path: Path,
        ms: Long,
    ): Boolean =
        suspendCancellableCoroutine { waiting ->
            val gesture = GestureDescription.Builder().setDisplayId(on).addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
            val started =
                service.dispatchGesture(
                    gesture,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(done: GestureDescription) = waiting.resume(true)

                        override fun onCancelled(done: GestureDescription) = waiting.resume(false)
                    },
                    null,
                )
            if (!started) waiting.resume(false)
        }

    private companion object {
        const val MOST = 1500
        const val WEB_VIEW = "android.webkit.WebView"
        const val TAP_MS = 60L
        const val SWIPE_MS = 300L
    }
}
