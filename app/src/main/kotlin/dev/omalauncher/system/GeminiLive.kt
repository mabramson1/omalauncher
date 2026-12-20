package dev.omalauncher.system

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.os.Process
import android.os.SystemClock
import android.util.Log
import dev.omalauncher.linux.ScreenControl
import dev.omalauncher.widgets.runtime.MediaListener
import kotlinx.coroutines.delay

class GeminiLive(
    private val context: Context,
    private val control: () -> ScreenControl?,
) {
    val installed get() = GEMINI.any { context.packageManager.getLaunchIntentForPackage(it) != null }

    fun live(): Boolean {
        val posted = MediaListener.connected?.let { runCatching { it.activeNotifications }.getOrNull() } ?: return false
        return posted.any { sbn ->
            sbn.packageName in GEMINI &&
                sbn.isOngoing &&
                (sbn.notification.category == Notification.CATEGORY_CALL || LIVE.containsMatchIn(sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()))
        }
    }

    suspend fun start(share: Boolean): Boolean {
        val c = control()
        val back = c?.front()?.pkg?.takeIf { it != context.packageName && it !in GEMINI }
        val shortcut = openShortcut()
        if (!shortcut && !openApp()) return false
        if (c == null) return true
        var inLive = shortcut
        var shared = !share
        val until = SystemClock.uptimeMillis() + FIND_MS
        while (SystemClock.uptimeMillis() < until && !shared) {
            delay(STEP_MS)
            val view = c.read() ?: continue
            if (view.app.pkg !in GEMINI) continue
            if (!inLive) {
                val live = view.nodes.indexOfFirst { it.click && it.said.any(LIVE_BUTTON::matches) }
                if (live >= 0 && c.tap(view.ids[live])) inLive = true
                continue
            }
            val screen = view.nodes.indexOfFirst { node -> node.click && node.said.any { SHARE.containsMatchIn(it) } }
            if (screen >= 0 && c.tap(view.ids[screen])) shared = true
        }
        if (!shared || back == null) return true
        val asked = SystemClock.uptimeMillis() + CONSENT_MS
        while (SystemClock.uptimeMillis() < asked) {
            delay(STEP_MS)
            val front = c.front()?.pkg ?: continue
            if (front !in GEMINI && front !in SYSTEM) break
        }
        runCatching { c.open(back) }.onFailure { Log.w(TAG, "couldn't go back to $back", it) }
        return true
    }

    private fun openShortcut(): Boolean {
        val apps = context.getSystemService(LauncherApps::class.java) ?: return false
        if (!runCatching { apps.hasShortcutHostPermission() }.getOrDefault(false)) return false
        for (pkg in GEMINI) {
            val query = ShortcutQuery().setPackage(pkg).setQueryFlags(ShortcutQuery.FLAG_MATCH_MANIFEST or ShortcutQuery.FLAG_MATCH_DYNAMIC)
            val found = runCatching { apps.getShortcuts(query, Process.myUserHandle()) }.getOrNull().orEmpty()
            val live = found.firstOrNull { s -> LIVE.containsMatchIn(s.id) || LIVE.containsMatchIn(s.shortLabel?.toString().orEmpty()) } ?: continue
            if (runCatching { apps.startShortcut(pkg, live.id, null, null, Process.myUserHandle()) }.isSuccess) return true
        }
        return false
    }

    private fun openApp(): Boolean {
        val intent = GEMINI.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) } ?: return false
        return runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    companion object {
        private const val TAG = "gemini-live"
        val GEMINI = setOf("com.google.android.apps.bard", "com.google.android.googlequicksearchbox")
        private val SYSTEM = setOf("com.android.systemui", "com.google.android.permissioncontroller", "com.android.permissioncontroller")
        private val LIVE = Regex("\\blive\\b", RegexOption.IGNORE_CASE)
        private val LIVE_BUTTON = Regex("^(gemini )?live$|^(start|talk|go) live$", RegexOption.IGNORE_CASE)
        private val SHARE = Regex("share (your )?screen", RegexOption.IGNORE_CASE)
        val ASKED = Regex("\\b(go|start|let'?s talk|talk) live\\b|\\bgemini live\\b|\\blive with gemini\\b", RegexOption.IGNORE_CASE)
        private const val FIND_MS = 8_000L
        private const val CONSENT_MS = 30_000L
        private const val STEP_MS = 250L
    }
}
