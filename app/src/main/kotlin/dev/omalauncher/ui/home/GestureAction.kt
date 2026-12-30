package dev.omalauncher.ui.home

import dev.omalauncher.linux.agentPrompt
import android.content.ComponentName
import dev.omalauncher.R
import dev.omalauncher.apps.appOf
import dev.omalauncher.apps.open
import dev.omalauncher.system.SystemShade
import dev.omalauncher.Runtime
import dev.omalauncher.linux.PhiScrub
import dev.omalauncher.linux.agentInvocation
import dev.omalauncher.theme.Style
import dev.omalauncher.ScreenAgent
import dev.omalauncher.SettingsPage

internal sealed interface GestureAction {
    data object Nothing : GestureAction

    data object Lock : GestureAction

    data object Drawer : GestureAction

    data object Voice : GestureAction

    data object Settings : GestureAction

    data class Panel(
        val file: String,
    ) : GestureAction

    data class App(
        val app: String,
    ) : GestureAction

    data class Listed(
        val key: String,
    ) : GestureAction

    data class Shade(
        val shade: SystemShade,
    ) : GestureAction

    data class Command(
        val command: String,
    ) : GestureAction

    data class Prompt(
        val prompt: String,
    ) : GestureAction

    companion object {
        const val APP = "app:"
        const val RUN = "run:"
        const val ASK = "ask:"
        const val LIVE = "live:"
        val ASKS = setOf(APP, RUN, ASK, LIVE)

        fun parse(choice: String): GestureAction {
            val c = choice.trim()
            return when {
                c.isEmpty() || c == Gestures.NONE -> Nothing
                c == Gestures.LOCK -> Lock
                c == DRAWER -> Drawer
                c == VOICE -> Voice
                c == SETTINGS -> Settings
                c == SystemShade.SPLIT -> Shade(SystemShade.Notifications)
                LISTED.matches(c) -> Listed(c)
                c.startsWith(APP) -> c.removePrefix(APP).trim().takeIf(String::isNotEmpty)?.let(::App) ?: Nothing
                c.startsWith(RUN) -> c.removePrefix(RUN).trim().takeIf(String::isNotEmpty)?.let(::Command) ?: Nothing
                c.startsWith(ASK) -> c.removePrefix(ASK).trim().takeIf(String::isNotEmpty)?.let(::Prompt) ?: Nothing
                else -> SystemShade.forAction(c)?.let(::Shade) ?: Panel(c)
            }
        }

        fun write(action: GestureAction): String =
            when (action) {
                Nothing -> Gestures.NONE
                Lock -> Gestures.LOCK
                Drawer -> DRAWER
                Voice -> VOICE
                Settings -> SETTINGS
                is Panel -> action.file
                is App -> APP + action.app
                is Listed -> action.key
                is Shade -> action.shade.action
                is Command -> RUN + action.command
                is Prompt -> ASK + action.prompt
            }

        private val LISTED = Regex("[aslo]:.+")
        const val DRAWER = "drawer"
        const val VOICE = "voice"
        const val SETTINGS = "settings"
    }
}

internal fun Runtime.askAgent(
    state: LauncherState,
    prompt: String,
) {
    val p = agentPrompt(prompt.trim()).trim()
    if (p.isEmpty()) return
    val agent = agents.default ?: return state.show(SettingsPage.Agents)
    terminal("${agentInvocation(agent.bin, p)}; exec bash", agent.name, agent)
}

internal fun Runtime.findApp(app: String) =
    androidApps.apps.firstOrNull { it.key == app } ?: ComponentName.unflattenFromString(app)?.let { c -> androidApps.apps.firstOrNull { it.component == c } }
        ?: androidApps.apps.firstOrNull { it.profile == null && it.component.packageName == app }

internal fun Runtime.gestureAction(
    choice: String,
    state: LauncherState,
    onLockOff: () -> Unit = { state.show(SettingsPage.Gestures) },
): (() -> Unit)? =
    when (val action = GestureAction.parse(choice)) {
        GestureAction.Nothing -> null
        GestureAction.Lock -> if (gestures.canLock) ({ if (!ScreenAgent.lock()) onLockOff() }) else null
        GestureAction.Drawer -> ({ state.open() })
        GestureAction.Voice -> ({ openVoice() })
        GestureAction.Settings -> ({ state.show() })
        is GestureAction.Panel -> ({ panelOf(action.file)?.let(state::openPull) })
        is GestureAction.App -> ({ findApp(action.app)?.let(androidApps::open) ?: state.show(SettingsPage.Gestures) })
        is GestureAction.Listed -> ({ appOf(this, action.key)?.open(this) ?: state.show(SettingsPage.Gestures) })
        is GestureAction.Shade -> ({ openSystemShade(action.shade, state) })
        is GestureAction.Command -> ({ terminal("${action.command}; exec bash", gestures.context.getString(R.string.activity_terminal)) })
        is GestureAction.Prompt -> ({ askAgent(state, action.prompt) })
    }
