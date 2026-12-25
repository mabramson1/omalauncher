package dev.omalauncher.linux

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import dev.omalauncher.BuildConfig
import dev.omalauncher.MainActivity
import dev.omalauncher.OwlAppActivity
import dev.omalauncher.R
import dev.omalauncher.system.AgentAsk
import dev.omalauncher.system.declares
import dev.omalauncher.system.postLinuxNotification
import dev.omalauncher.widgets.AppWidgets
import dev.omalauncher.widgets.WidgetServices
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.runtime.PhoneSms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class AndroidCommands(
    private val context: Context,
    private val isOwlApp: (String) -> Boolean,
    private val appWidgets: () -> AppWidgets,
    private val activePage: () -> Int,
    private val services: () -> WidgetServices,
    private val agentsMayUsePhone: () -> Boolean,
    private val agentsMayText: () -> Boolean,
    private val agentsMayUseMcp: () -> Boolean,
    private val screen: () -> ScreenCommands,
) {
    val all: Map<String, PhoneCommand> =
        linkedMapOf(
            "notify" to { args -> notify(args) },
            "sms" to { args -> sms(args) },
            "calls" to { args -> calls(args.getOrNull(0)) },
            "appwidgets" to { args -> androidWidgets(args.filter { it.isNotEmpty() }) },
            "android" to { args -> android(args.getOrNull(0).orEmpty()) },
            "do" to { args -> act(args) },
            "mcp" to { args -> mcp(args.getOrNull(0).orEmpty()) },
            "game" to { args -> withContext(Dispatchers.Default) { gameCommand(args) } },
        )

    private val server = PhoneMcp(BuildConfig.VERSION_NAME, ::android, ::act, ::sms, ::calls) { args -> withContext(Dispatchers.Default) { screen().run(args) } }

    private suspend fun mcp(request: String): PhoneAnswer = if (!agentsMayUseMcp()) PhoneAnswer.Denied(MCP_OFF) else PhoneAnswer.Ok(server.handle(request))

    private suspend fun androidWidgets(args: List<String>): PhoneAnswer {
        val widgets = appWidgets()
        return when (args.firstOrNull()) {
            null -> {
                val pm = context.packageManager
                val me = Process.myUserHandle()
                val offered =
                    withContext(Dispatchers.IO) {
                        widgets.providers().map { info ->
                            val (w, h) = widgets.cellsOf(info)
                            Obj(
                                mapOf(
                                    "provider" to Str(info.provider.flattenToShortString()),
                                    "label" to Str(info.loadLabel(pm)),
                                    "w" to Num(w.toDouble()),
                                    "h" to Num(h.toDouble()),
                                    "work" to bool(info.profile != me),
                                ),
                            )
                        }
                    }
                PhoneAnswer.Ok(Lst(offered))
            }
            "placed" ->
                PhoneAnswer.Ok(
                    Lst(
                        widgets.items.map {
                            Obj(mapOf("id" to Num(it.id.toDouble()), "provider" to Str(it.provider.flattenToShortString()), "page" to Num(it.page.toDouble())))
                        },
                    ),
                )
            "add" -> {
                val name = args.getOrNull(1) ?: return PhoneAnswer.Usage("appwidgets add <provider> [page]")
                val page = args.getOrNull(2)?.let { it.toIntOrNull() ?: return PhoneAnswer.Usage("page: a number") } ?: activePage()
                val all = withContext(Dispatchers.IO) { widgets.providers() }
                val wanted = ComponentName.unflattenFromString(name)
                val matches = if (wanted != null) all.filter { it.provider == wanted } else all.filter { it.provider.packageName == name }
                val info =
                    when (matches.size) {
                        0 -> return PhoneAnswer.Error("no widget $name on this phone; omalauncher appwidgets lists them")
                        1 -> matches[0]
                        else -> return PhoneAnswer.Usage("$name has ${matches.size} widgets; name one: " + matches.joinToString { it.provider.flattenToShortString() })
                    }
                val id = widgets.allocate()
                if (!widgets.bind(id, info)) {
                    widgets.discard(id)
                    return PhoneAnswer.Denied(NO_BIND)
                }
                widgets.add(id, page)
                val placed = widgets.items.firstOrNull { it.id == id } ?: return PhoneAnswer.Error("the widget couldn't be placed")
                PhoneAnswer.Ok(Obj(mapOf("id" to Num(id.toDouble()), "page" to Num(placed.page.toDouble()))))
            }
            "remove" -> {
                val id = args.getOrNull(1)?.toIntOrNull() ?: return PhoneAnswer.Usage("appwidgets remove <id>")
                val item = widgets.items.firstOrNull { it.id == id } ?: return PhoneAnswer.Error("no Android widget $id on home")
                widgets.remove(item.key)
                PhoneAnswer.Ok(null)
            }
            else -> PhoneAnswer.Usage("appwidgets [placed | add <provider> [page] | remove <id>]")
        }
    }

    private fun notify(args: List<String>): PhoneAnswer {
        val parsed = parseNotify(args, isOwlApp)
        if (parsed is NotifyTarget.Fail) return parsed.answer
        val target = parsed as NotifyTarget.Ready
        val open =
            target.app?.let { OwlAppActivity.intent(context, it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                ?: Intent(context, MainActivity::class.java)
        val posted = context.postLinuxNotification(target.title, target.text, open)
        return if (posted) PhoneAnswer.Ok(null) else PhoneAnswer.Denied(NO_NOTIFICATIONS)
    }

    private suspend fun android(source: String): PhoneAnswer {
        if (!agentsMayUsePhone()) return PhoneAnswer.Denied(PHONE_OFF)
        val name = source.removePrefix("android.")
        if (name in PRIVATE && !agentsMayText()) return PhoneAnswer.Denied(TEXTS_OFF)
        if (name !in PhoneGate.SOURCES) return PhoneAnswer.Usage("android: one of ${PhoneGate.SOURCES.joinToString(", ")}")
        return read(name)?.let { PhoneAnswer.Ok(it) } ?: PhoneAnswer.Error("android.$name said nothing in ${SOURCE_MS / 1000} s")
    }

    private suspend fun read(name: String): Value? {
        val s = services()
        val now = withContext(Dispatchers.Main) { runCatching { s.android(name) }.getOrNull() }
        return now ?: s.androidUpdates(name)?.let { flow -> withTimeoutOrNull(SOURCE_MS) { flow.first() } }
    }

    internal val linkPhone: ComputerLink.Phone =
        object : ComputerLink.Phone {
            override suspend fun read(source: String) = this@AndroidCommands.read(source)

            override fun updates(source: String) = services().androidUpdates(source)

            override suspend fun act(
                who: String,
                words: List<String>,
            ) = perform("$who: ", words)
        }

    private suspend fun act(words: List<String>): PhoneAnswer {
        if (!agentsMayUsePhone()) return PhoneAnswer.Denied(PHONE_OFF)
        if (words.firstOrNull() in PRIVATE && !agentsMayText()) return PhoneAnswer.Denied(TEXTS_OFF)
        return perform("", words)
    }

    private suspend fun perform(
        who: String,
        words: List<String>,
    ): PhoneAnswer {
        val name = words.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return PhoneAnswer.Usage("do: an action and its arguments, as a widget writes them")
        val args = words.drop(1).map(::launcherArgument)
        val gate = PhoneGate.gate(name, (args.firstOrNull() as? Str)?.v) ?: return PhoneAnswer.Usage("do: $name${(args.firstOrNull() as? Str)?.let { " ${it.v}" }.orEmpty()} isn't one an agent may do; see omalauncher --help")
        if (name == "sms" && (args.firstOrNull() as? Str)?.v == "send") return text(who, words.getOrNull(2).orEmpty(), words.drop(3).joinToString(" "))
        if (gate == PhoneGate.Gate.Ask) allowed(who + name + "(" + args.joinToString(", ") { Json.write(it) ?: it.toString() } + ")")?.let { return it }
        withContext(Dispatchers.Main) { services().act(name, args) {} }
        return PhoneAnswer.Ok(null)
    }

    private suspend fun allowed(what: String): PhoneAnswer? =
        when (AgentAsk.ask(context, what, ASK_MS)) {
            null -> PhoneAnswer.Denied(NO_NOTIFICATIONS)
            false -> PhoneAnswer.Error("the user didn't allow it")
            true -> null
        }

    private suspend fun text(
        who: String,
        to: String,
        body: String,
    ): PhoneAnswer {
        val number = PhoneSms.numberOf(to) ?: return PhoneAnswer.Usage("sms send: <number> <text>; $to isn't a phone number (omalauncher android calls lists the contacts and theirs)")
        if (body.isBlank()) return PhoneAnswer.Usage("sms send: <number> <text>")
        val sms = services().sms
        val name = withContext(Dispatchers.IO) { sms.nameOf(number) }
        allowed(who + context.getString(R.string.linux_ask_text, if (name == null) number else "$name ($number)", body))?.let { return it }
        val sent = withContext(Dispatchers.Main) { sms.deliver(number, body) }
        return PhoneAnswer.Ok(Obj(mapOf("sent" to bool(sent), "opened" to bool(!sent))))
    }

    private suspend fun sms(args: List<String>): PhoneAnswer {
        if (args.firstOrNull() == "send") return act(listOf("sms") + args)
        if (!agentsMayUsePhone()) return PhoneAnswer.Denied(PHONE_OFF)
        if (!agentsMayText()) return PhoneAnswer.Denied(TEXTS_OFF)
        if (!context.declares(Manifest.permission.READ_SMS)) return PhoneAnswer.Denied(NO_PLAY_TEXTS)
        val n = limit(args.firstOrNull()) ?: return PhoneAnswer.Usage("limit: 1 to $MOST_LISTED")
        val texts = withContext(Dispatchers.IO) { services().sms.texts(n) } ?: return PhoneAnswer.Denied(NOT_ALLOWED.format("texts"))
        return PhoneAnswer.Ok(Lst(texts))
    }

    private suspend fun calls(count: String?): PhoneAnswer {
        if (!agentsMayUsePhone()) return PhoneAnswer.Denied(PHONE_OFF)
        if (!agentsMayText()) return PhoneAnswer.Denied(TEXTS_OFF)
        if (!context.declares(Manifest.permission.READ_CALL_LOG)) return PhoneAnswer.Denied(NO_PLAY_CALLS)
        val n = limit(count) ?: return PhoneAnswer.Usage("limit: 1 to $MOST_LISTED")
        val past = withContext(Dispatchers.IO) { services().calls.history(n) } ?: return PhoneAnswer.Denied(NOT_ALLOWED.format("call log"))
        return PhoneAnswer.Ok(Lst(past))
    }

    private fun limit(word: String?): Int? = if (word.isNullOrEmpty()) LISTED else word.toIntOrNull()?.takeIf { it in 1..MOST_LISTED }

    private companion object {
        const val MCP_OFF = "agents.mcp is off in style.toml, so the phone's MCP server is off"
        const val PHONE_OFF = "agents.phone is off in style.toml, so agents can't read the phone or act on it"
        const val TEXTS_OFF = "agents.texts is off in style.toml, so agents can't read texts and calls or send one"
        const val NO_PLAY_TEXTS = "this launcher, from Google Play, may not read texts; the one from GitHub does once allowed"
        const val NO_PLAY_CALLS = "this launcher, from Google Play, may not read the call log; the one from GitHub does once allowed"
        val PRIVATE = setOf("sms", "calls")
        const val LISTED = 20
        const val MOST_LISTED = 200
        const val SOURCE_MS = 10_000L
        const val ASK_MS = 110_000L

        const val NO_BIND = "Android hasn't let the launcher add widgets yet; add one from home's menu (add android widget) once and tick always allow"
        const val NO_NOTIFICATIONS = "the launcher may not post notifications; turn them on in its settings (permissions), or the \"agents and scripts\" ones in Android's"
    }
}

internal sealed class NotifyTarget {
    data class Ready(
        val app: String?,
        val title: String,
        val text: String?,
    ) : NotifyTarget()

    class Fail(
        val answer: PhoneAnswer,
    ) : NotifyTarget()
}

internal fun parseNotify(
    args: List<String>,
    isOwlApp: (String) -> Boolean,
): NotifyTarget {
    val (app, rest) =
        when (args.firstOrNull()) {
            "--app" -> {
                val raw = args.getOrNull(1)
                if (raw.isNullOrBlank()) return NotifyTarget.Fail(PhoneAnswer.Usage("notify: --app needs a file name"))
                if ('/' in raw || '\\' in raw || raw.startsWith(".")) return NotifyTarget.Fail(PhoneAnswer.Usage("notify: invalid owl app '$raw'"))
                val name = if (raw.endsWith(".owl")) raw else "$raw.owl"
                name to args.drop(2)
            }
            "--" -> null to args.drop(1)
            else -> null to args
        }
    if (rest.size > 2) return NotifyTarget.Fail(PhoneAnswer.Usage("notify: [--app <file>] <title> [text]"))
    val title = rest.getOrNull(0).orEmpty()
    if (title.isBlank()) return NotifyTarget.Fail(PhoneAnswer.Usage("notify: a title"))
    if (app != null && !isOwlApp(app)) return NotifyTarget.Fail(PhoneAnswer.Error("no such owl app: $app"))
    val text = rest.getOrNull(1)?.takeIf { it.isNotEmpty() }
    return NotifyTarget.Ready(app, title, text)
}
