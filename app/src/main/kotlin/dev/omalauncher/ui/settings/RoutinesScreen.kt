package dev.omalauncher.ui.settings

import dev.omalauncher.ui.laysOutTextBeforeKeys
import android.Manifest
import dev.omalauncher.ScreenAgent
import dev.omalauncher.system.declares
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import android.content.Intent
import android.content.Context
import android.app.role.RoleManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.system.BrowserLink
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.PanelSearchField
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextDialog
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.landsOn
import dev.omalauncher.system.HomeSchedule
import java.util.Locale
import android.app.NotificationManager
import android.os.Build
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.omalauncher.system.LiveUpdates

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutinesScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val style = runtime.style
    val rules = LauncherStyle.style[Style.HOME_SCHEDULE]
    val prompts = LauncherStyle.style[Style.QUICK_PROMPTS]
    val scrub = LauncherStyle.style[Style.SCRUB_PHI]
    val tiles = LauncherStyle.style[Style.QUICK_TILES]
    var addingRule by remember { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf<String?>(null) }
    var addingPrompt by remember { mutableStateOf(false) }
    var editingTile by remember { mutableStateOf<Int?>(null) }
    var tileProblem by remember { mutableStateOf<String?>(null) }

    fun saveTile(
        index: Int,
        action: String?,
    ) {
        val list = MutableList(maxOf(tiles.size, index + 1)) { tiles.getOrNull(it) ?: NO_TILE }
        list[index] = action ?: NO_TILE
        style.update { it.with(Style.QUICK_TILES, list.dropLastWhile { a -> a == NO_TILE }) }
    }

    fun saveRules(list: List<String>) {
        style.update { it.with(Style.HOME_SCHEDULE, list) }
        runtime.routines.tick()
    }

    fun savePrompts(list: List<String>) = style.update { it.with(Style.QUICK_PROMPTS, list) }

    OverlayPanel(stringResource(R.string.routines_title), onDismiss, actions = { PageReset(style, PageSettings.routines, R.string.page_reset_routines) }, contentWidth = ReadingWidth) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.routines_schedule))
            Note(stringResource(R.string.routines_schedule_hint))
            val active = runtime.routines.active
            val labels = runtime.androidApps.apps.associate { it.component.packageName to it.label }
            for ((i, rule) in rules.withIndex()) {
                val parsed = HomeSchedule.parse(listOf(rule)).rules.firstOrNull()
                val now = parsed != null && active.any { it == parsed }
                ListRow(readable(rule, labels), if (now) stringResource(R.string.routines_active) else null, up = if (i > 0) ({ saveRules(rules.moved(i, -1)) }) else null) {
                    saveRules(rules - rule)
                }
            }
            if (rules.any { "dnd" in it.lowercase().split(' ') } && !runtime.routines.dndAllowed) Note(stringResource(R.string.routines_dnd_needs_access))
            BracketAction(stringResource(R.string.routines_add_rule), Palette.accent, Modifier.offset(x = (-8).dp)) { addingRule = true }
            val cues = LauncherStyle.style[Style.ROUTINE_CUES]
            SwitchRow(stringResource(R.string.routines_cues), stringResource(R.string.routines_cues_hint), cues, turnOn = { style.update { it.with(Style.ROUTINE_CUES, true) } }, turnOff = { style.update { it.with(Style.ROUTINE_CUES, false) } })

            Spacer(Modifier.height(8.dp))
            Heading(stringResource(R.string.routines_prompts))
            Note(stringResource(R.string.routines_prompts_hint))
            for ((i, prompt) in prompts.withIndex()) {
                ListRow(prompt, null, up = if (i > 0) ({ savePrompts(prompts.moved(i, -1)) }) else null) { savePrompts(prompts - prompt) }
            }
            BracketAction(stringResource(R.string.routines_add_prompt), Palette.accent, Modifier.offset(x = (-8).dp)) { addingPrompt = true }

            Spacer(Modifier.height(8.dp))
            Heading(stringResource(R.string.routines_tiles))
            Note(stringResource(R.string.routines_tiles_hint))
            for (i in 0 until TILES) {
                val action = tiles.getOrNull(i)?.takeIf { it != NO_TILE }
                Row(Modifier.fillMaxWidth().card().clickable { editingTile = i }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText(stringResource(R.string.routines_tile, i + 1), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                        BasicText(action ?: "—", style = Mono.copy(fontSize = TextSize.Body))
                    }
                    if (action != null) BracketAction(stringResource(R.string.routines_remove), Palette.red) { saveTile(i, null) }
                }
            }
            tileProblem?.let { BasicText(it, style = Mono.copy(color = Palette.red, fontSize = TextSize.Small)) }

            Spacer(Modifier.height(8.dp))
            SwitchRow(
                stringResource(R.string.routines_scrub),
                stringResource(if (scrub) R.string.routines_scrub_on else R.string.routines_scrub_off),
                scrub,
                turnOn = { style.update { it.with(Style.SCRUB_PHI, true) } },
                turnOff = { style.update { it.with(Style.SCRUB_PHI, false) } },
            )

            Spacer(Modifier.height(8.dp))
            Heading(stringResource(R.string.routines_agents_devices))
            for ((flag, title, hint) in AGENT_SWITCHES) {
                val on = LauncherStyle.style[flag]
                SwitchRow(stringResource(title), stringResource(hint), on, turnOn = { style.update { it.with(flag, true) } }, turnOff = { style.update { it.with(flag, false) } })
                if (flag == Style.AGENTS_MCP && on && LauncherStyle.style[Style.AGENTS_PHONE]) McpAgentsNote(runtime)
                if (flag == Style.LIVE_UPDATES && on) LiveUpdatesCard(runtime)
            }
            if (LauncherStyle.style[Style.LINK_PHONE]) BrowserLinkCard(runtime.browserLink)
            AssistantCard()
            ScreenTasksCard(runtime) { scheduling = it }
            ScreenNotesCard(runtime)
        }
    }
    if (addingRule) {
        RuleDialog(runtime, onDismiss = { addingRule = false }) { rule ->
            addingRule = false
            saveRules(rules + rule)
        }
    }
    scheduling?.let { task ->
        RuleDialog(runtime, startHours = SCHEDULE_HOURS, startThen = "task:$task", onDismiss = { scheduling = null }) { rule ->
            scheduling = null
            saveRules(rules + rule)
        }
    }
    editingTile?.let { i ->
        ActionDialog(runtime, stringResource(R.string.routines_tile, i + 1), tiles.getOrNull(i)?.takeIf { it != NO_TILE }.orEmpty(), onDismiss = { editingTile = null }) { text ->
            editingTile = null
            val action = text.trim()
            tileProblem = if (action.isEmpty()) null else HomeSchedule.actionProblem(action)
            if (tileProblem == null) saveTile(i, action.ifEmpty { null })
        }
    }
    if (addingPrompt) {
        TextDialog(stringResource(R.string.routines_add_prompt), "", stringResource(R.string.gestures_set), onDismiss = { addingPrompt = false }) { text ->
            addingPrompt = false
            text.trim().takeIf { it.isNotEmpty() && it !in prompts }?.let { savePrompts(prompts + it) }
        }
    }
}

internal fun readable(
    rule: String,
    labels: Map<String, String>,
): String {
    val words = rule.trim().split(Regex("\\s+"))
    val i = words.indexOfFirst { it.equals("hide", ignoreCase = true) }
    if (i < 0 || i + 1 >= words.size) return rule
    val apps = words[i + 1].split(',').joinToString(", ") { labels[it] ?: it }
    return (words.take(i + 1) + apps + words.drop(i + 2)).joinToString(" ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantCard() {
    val context = LocalContext.current
    var held by remember { mutableStateOf(assistantHeld(context)) }
    var seesScreen by remember { mutableStateOf(ScreenAgent.on) }
    LifecycleResumeEffect(Unit) {
        held = assistantHeld(context)
        seesScreen = ScreenAgent.on
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.routines_assistant_title), style = Mono.copy(fontSize = TextSize.Item))
        Note(stringResource(if (held) R.string.routines_assistant_on else R.string.routines_assistant_off))
        if (!seesScreen && ScreenAgent.declared(context)) Note(stringResource(R.string.routines_assistant_needs_screen))
        if (context.declares(Manifest.permission.READ_SMS)) Note(stringResource(R.string.voice_assistant_texts))
        FlowRow(Modifier.offset(x = (-8).dp)) {
            BracketAction(stringResource(if (held) R.string.routines_assistant_change else R.string.routines_assistant_set), if (held) Palette.muted else Palette.accent) {
                val voiceInput = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(voiceInput) }.onFailure {
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
    }
}

private fun assistantHeld(context: Context): Boolean = context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenTasksCard(
    runtime: Runtime,
    onSchedule: (String) -> Unit,
) {
    var names by remember { mutableStateOf(runtime.taskNames()) }
    LifecycleResumeEffect(Unit) {
        names = runtime.taskNames()
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.routines_tasks_title), style = Mono.copy(fontSize = TextSize.Item))
        if (names.isEmpty()) Note(stringResource(R.string.routines_tasks_none))
        for (name in names) {
            Note(stringResource(R.string.routines_tasks_steps, name, runtime.taskSteps(name)))
            FlowRow(Modifier.offset(x = (-8).dp)) {
                BracketAction(stringResource(R.string.routines_tasks_run), Palette.accent) { runtime.runScreenTask(name) }
                BracketAction(stringResource(R.string.routines_tasks_schedule), Palette.accent) { onSchedule(name) }
                BracketAction(stringResource(R.string.task_button_add), Palette.accent) { runtime.addTaskButton(name) }
                BracketAction(stringResource(R.string.routines_tasks_forget), Palette.red) {
                    runtime.forgetTask(name)
                    names = runtime.taskNames()
                }
            }
        }
    }
}

@Composable
private fun McpAgentsNote(runtime: Runtime) {
    val names = runtime.agents.installed.filter { it.bin in MCP_AGENTS }.map { it.name }
    Note(if (names.isEmpty()) stringResource(R.string.routines_mcp_none) else stringResource(R.string.routines_mcp_for, names.joinToString(", ")))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveUpdatesCard(runtime: Runtime) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(promotionAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = promotionAllowed(context)
        onPauseOrDispose {}
    }
    val scope = rememberCoroutineScope()
    var tried by remember { mutableStateOf<LiveUpdates.Promotion?>(null) }
    val title = stringResource(R.string.routines_live_try_title)
    val text = stringResource(R.string.routines_live_try_text)
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            Note(stringResource(R.string.routines_live_old))
            return@Column
        }
        Note(stringResource(if (allowed) R.string.routines_live_allowed else R.string.routines_live_blocked))
        FlowRow(Modifier.offset(x = (-8).dp)) {
            if (!allowed) {
                BracketAction(stringResource(R.string.routines_live_allow), Palette.accent) {
                    val promotion = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(promotion) }.onFailure {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }
            BracketAction(stringResource(R.string.routines_live_try), Palette.muted) {
                scope.launch {
                    runtime.liveUpdates.show(LIVE_TRY, title, text, chip = title.take(LIVE_CHIP))
                    delay(LIVE_CHECK_MS)
                    tried = runtime.liveUpdates.promotion(LIVE_TRY)
                    delay(LIVE_TRY_MS - LIVE_CHECK_MS)
                    runtime.liveUpdates.clear(LIVE_TRY)
                }
            }
        }
        tried?.let {
            val said =
                when (it) {
                    LiveUpdates.Promotion.Promoted -> R.string.routines_live_promoted
                    LiveUpdates.Promotion.NotAllowed -> R.string.routines_live_blocked
                    LiveUpdates.Promotion.Unqualified -> R.string.routines_live_unqualified
                    LiveUpdates.Promotion.Missing -> R.string.routines_live_missing
                }
            Note(stringResource(said))
        }
        val style = runtime.style
        SwitchRow(
            stringResource(R.string.routines_live_timer),
            stringResource(R.string.routines_live_timer_hint),
            LauncherStyle.style[Style.LIVE_TIMER],
            turnOn = { style.update { it.with(Style.LIVE_TIMER, true) } },
            turnOff = { style.update { it.with(Style.LIVE_TIMER, false) } },
        )
        SwitchRow(
            stringResource(R.string.routines_live_steps),
            stringResource(R.string.routines_live_steps_hint),
            LauncherStyle.style[Style.LIVE_STEPS],
            turnOn = { style.update { it.with(Style.LIVE_STEPS, true) } },
            turnOff = { style.update { it.with(Style.LIVE_STEPS, false) } },
        )
        if (runtime.liveUpdates.onSamsung) {
            SwitchRow(
                stringResource(R.string.routines_live_samsung_card),
                stringResource(R.string.routines_live_samsung_card_hint),
                LauncherStyle.style[Style.LIVE_SAMSUNG],
                turnOn = { style.update { it.with(Style.LIVE_SAMSUNG, true) } },
                turnOff = { style.update { it.with(Style.LIVE_SAMSUNG, false) } },
            )
        }
        Note(stringResource(R.string.routines_live_samsung))
    }
}

private fun promotionAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenNotesCard(runtime: Runtime) {
    val context = LocalContext.current
    val notes = runtime.screenNotes
    var apps by remember { mutableStateOf(notes.apps()) }
    LifecycleResumeEffect(Unit) {
        apps = notes.apps()
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.routines_notes_title), style = Mono.copy(fontSize = TextSize.Item))
        if (apps.isEmpty()) Note(stringResource(R.string.routines_notes_none))
        for (pkg in apps) {
            val label = remember(pkg) { runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
            BasicText(label, style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small))
            for ((i, note) in notes.of(pkg).withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(note, Modifier.weight(1f), style = Mono.copy(fontSize = TextSize.Small))
                    BracketAction(stringResource(R.string.routines_tasks_forget), Palette.red) {
                        notes.remove(pkg, i + 1)
                        apps = notes.apps()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowserLinkCard(link: BrowserLink) {
    LifecycleResumeEffect(Unit) {
        link.refreshAddress()
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.routines_browser_title), style = Mono.copy(fontSize = TextSize.Item))
        val address = link.address
        when {
            link.failure != null -> Note(stringResource(R.string.routines_browser_failed, link.failure.orEmpty()))
            address == null -> Note(stringResource(R.string.routines_browser_no_wifi))
            else -> {
                Note(stringResource(R.string.routines_browser_open))
                BasicText(address, style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
                Note(stringResource(R.string.routines_browser_code))
                BasicText(link.code.chunked(3).joinToString(" "), style = Mono.copy(fontSize = TextSize.Title))
                if (address.startsWith("https")) Note(stringResource(R.string.routines_browser_warning))
            }
        }
        if (link.computers > 0) Note(stringResource(R.string.routines_browser_paired, link.computers))
        FlowRow(Modifier.offset(x = (-8).dp)) {
            BracketAction(stringResource(R.string.routines_browser_new_code), Palette.muted) { link.newCode() }
            if (link.computers > 0) BracketAction(stringResource(R.string.routines_browser_forget), Palette.red) { link.forget() }
        }
    }
}

private val AGENT_SWITCHES =
    listOf(
        Triple(Style.AGENTS_PHONE, R.string.routines_agents_phone, R.string.routines_agents_phone_hint),
        Triple(Style.AGENTS_TEXTS, R.string.routines_agents_texts, R.string.routines_agents_texts_hint),
        Triple(Style.AGENTS_MCP, R.string.routines_agents_mcp, R.string.routines_agents_mcp_hint),
        Triple(Style.AGENTS_BACKGROUND, R.string.routines_agents_background, R.string.routines_agents_background_hint),
        Triple(Style.LIVE_UPDATES, R.string.routines_live, R.string.routines_live_hint),
        Triple(Style.LINK_PHONE, R.string.routines_link_phone, R.string.routines_link_phone_hint),
    )

private val MCP_AGENTS = setOf("claude", "codex", "grok", "agy", "cursor-agent")

private const val LIVE_TRY = "try"
private const val LIVE_TRY_MS = 15_000L
private const val SCHEDULE_HOURS = "08:00-08:30"
private const val LIVE_CHECK_MS = 1_000L
private const val LIVE_CHIP = 12

private const val TILES = 3
internal const val NO_TILE = "-"

private fun List<String>.moved(
    i: Int,
    by: Int,
): List<String> {
    val out = toMutableList()
    val item = out.removeAt(i)
    out.add((i + by).coerceIn(0, out.size), item)
    return out
}

@Composable
private fun Heading(text: String) = BasicText(text, Modifier.landsOn(text), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))

@Composable
private fun Note(text: String) = BasicText(text, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))

@Composable
private fun ListRow(
    text: String,
    badge: String?,
    up: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().card(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(text, style = Mono.copy(fontSize = TextSize.Body))
            badge?.let { BasicText(it, style = Mono.copy(color = Palette.green, fontSize = TextSize.Small)) }
        }
        if (up != null) BracketAction("↑", Palette.muted, onClick = up)
        BracketAction(stringResource(R.string.routines_remove), Palette.red, onClick = onRemove)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleDialog(
    runtime: Runtime,
    startHours: String = "08:00-17:30",
    startThen: String = "",
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var days by remember { mutableStateOf("weekdays") }
    var hours by remember { mutableStateOf(startHours) }
    var page by remember { mutableStateOf("") }
    var near by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var radius by remember { mutableStateOf("400m") }
    var dnd by remember { mutableStateOf(false) }
    var hide by remember { mutableStateOf(emptySet<String>()) }
    var picking by remember { mutableStateOf(false) }
    var noPlace by remember { mutableStateOf(false) }
    var during by remember { mutableStateOf("") }
    var bluetooth by remember { mutableStateOf("") }
    var notified by remember { mutableStateOf("") }
    var charging by remember { mutableStateOf(false) }
    var then by remember { mutableStateOf(startThen) }
    val rule =
        listOfNotNull(
            days.trim().takeIf { it.isNotEmpty() },
            hours.trim().takeIf { it.isNotEmpty() },
            near?.let { (lat, lon) -> "near " + String.format(Locale.US, "%.4f,%.4f", lat, lon) + " " + radius.trim() },
            during.trim().takeIf { it.isNotEmpty() }?.let { "during " + quoted(it) },
            bluetooth.trim().takeIf { it.isNotEmpty() }?.let { "bluetooth " + quoted(it) },
            notified.trim().takeIf { it.isNotEmpty() }?.let { "notified " + quoted(it) },
            if (charging) "charging" else null,
            page.trim().takeIf { it.isNotEmpty() }?.let { "page $it" },
            if (dnd) "dnd" else null,
            hide.takeIf { it.isNotEmpty() }?.let { "hide " + it.joinToString(",") },
            then.trim().takeIf { it.isNotEmpty() }?.let { "do $it" },
        ).joinToString(" ")
    val problem = HomeSchedule.problem(rule)
    DialogFrame(onDismiss) {
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(stringResource(R.string.routines_add_rule), style = Mono.copy(fontSize = TextSize.Title))
        Field(stringResource(R.string.routines_days), days) { days = it }
        Field(stringResource(R.string.routines_hours), hours) { hours = it }
        Field(stringResource(R.string.routines_page), page) { page = it.filter(Char::isDigit).take(2) }
        FlowRow(Modifier.offset(x = (-8).dp)) {
            BracketAction(stringResource(if (near == null) R.string.routines_near_here else R.string.routines_anywhere), Palette.accent) {
                if (near != null) {
                    near = null
                } else {
                    near = runtime.location.lastPlace()
                    noPlace = near == null
                    if (near == null) runtime.location.request()
                }
            }
            BracketAction(stringResource(if (dnd) R.string.routines_dnd_on else R.string.routines_dnd_off), if (dnd) Palette.green else Palette.accent) { dnd = !dnd }
            BracketAction(
                if (hide.isEmpty()) stringResource(R.string.routines_hide_apps) else stringResource(R.string.routines_hiding, hide.size),
                if (hide.isEmpty()) Palette.accent else Palette.green,
            ) { picking = true }
        }
        if (near != null) Field(stringResource(R.string.routines_radius), radius) { radius = it }
        if (noPlace) Note(stringResource(R.string.routines_no_place))
        Field(stringResource(R.string.routines_during), during) { during = it }
        Field(stringResource(R.string.routines_bluetooth), bluetooth) { bluetooth = it }
        Field(stringResource(R.string.routines_notified), notified) { notified = it }
        BracketAction(stringResource(if (charging) R.string.routines_charging_on else R.string.routines_charging_off), if (charging) Palette.green else Palette.accent, Modifier.offset(x = (-8).dp)) { charging = !charging }
        Note(stringResource(R.string.routines_then))
        ActionPicker(runtime, then) { then = it }
        BasicText(rule, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        problem?.let { BasicText(it, style = Mono.copy(color = Palette.red, fontSize = TextSize.Small)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.store_cancel), Palette.muted, onClick = onDismiss)
            BracketAction(stringResource(R.string.store_add), if (problem == null) Palette.accent else Palette.muted) { if (problem == null) onAdd(rule) }
        }
        }
    }
    if (picking) {
        AppsPick(runtime, hide, onDismiss = { picking = false }) { hide = it }
    }
}

private fun quoted(text: String) = if (text.any(Char::isWhitespace)) "\"" + text.replace("\"", "") + "\"" else text

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    Column {
        BasicText(label, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = Mono.copy(fontSize = TextSize.Item),
            cursorBrush = SolidColor(Palette.accent),
            modifier =
                Modifier
                    .laysOutTextBeforeKeys()
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    .clip(LauncherStyle.shape(8.dp))
                    .background(Palette.background)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun AppsPick(
    runtime: Runtime,
    picked: Set<String>,
    onDismiss: () -> Unit,
    onPick: (Set<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val apps = runtime.androidApps.apps.filter { it.profile == null }.distinctBy { it.component.packageName }.sortedBy { it.label.lowercase() }
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.routines_hide_apps), style = Mono.copy(fontSize = TextSize.Title))
        PanelSearchField(query, { query = it }, stringResource(R.string.gestures_search_apps), autoFocus = false)
        val q = query.trim()
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(apps.filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) }, key = { it.component.packageName }) { app ->
                val pkg = app.component.packageName
                val on = pkg in picked
                BasicText(
                    (if (on) "■ " else "□ ") + app.label,
                    Modifier.fillMaxWidth().clickable { onPick(if (on) picked - pkg else picked + pkg) }.padding(vertical = 10.dp),
                    style = Mono.copy(fontSize = TextSize.Item, color = if (on) Palette.accent else Palette.foreground),
                    maxLines = 1,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.routines_done), Palette.accent, onClick = onDismiss)
        }
    }
}
