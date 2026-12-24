package dev.omalauncher.linux

import android.Manifest
import android.content.Context
import android.os.FileObserver
import android.util.Log
import androidx.annotation.AnyThread
import dev.omalauncher.BuildConfig
import dev.omalauncher.MainActivity
import dev.omalauncher.OwlAppActivity
import dev.omalauncher.storage.PhoneFolders
import dev.omalauncher.PickActivity
import dev.omalauncher.R
import dev.omalauncher.storage.mimeOf
import dev.omalauncher.widgets.AppWidgets
import dev.omalauncher.widgets.WidgetServices
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.runtime.battery
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.core.content.FileProvider
import dev.omalauncher.system.AgentAsk
import dev.omalauncher.system.declares
import dev.omalauncher.system.postLinuxNotification
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import dev.omalauncher.upgrade.writeAtomically
import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.runtime.Aap
import dev.omalauncher.widgets.runtime.AirPods
import dev.omalauncher.widgets.runtime.PhoneCalendar
import dev.omalauncher.widgets.runtime.PhoneLocation
import dev.omalauncher.widgets.runtime.PhoneSms
import dev.omalauncher.widgets.runtime.StepCounter
import dev.omalauncher.widgets.runtime.Surroundings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

private const val TAG = "phone"

/**
 * Only what the launcher was already allowed: nothing here asks for a permission; a widget's tap does that. A
 * request is a file in the runtime dir's phone/ (<id>.req, the command and its arguments, each ended by a NUL, so a
 * text can span lines), the answer <id>.done: `ok` and then the JSON, or `usage: ...`, `denied: ...` or `error: ...`,
 * which the script tells apart by exit code; like owl-send's inbox. <id>.ack, made as soon as a request is seen,
 * tells the script the launcher is listening, so it waits longer for a slow answer.
 */
class PhoneBridge(
    private val context: Context,
    private val proot: Proot,
    private val location: PhoneLocation,
    private val visible: () -> Boolean,
    private val calendar: PhoneCalendar,
    private val steps: StepCounter,
    private val airpods: () -> AirPods,
    private val surroundings: () -> Surroundings,
    private val folders: PhoneFolders,
    private val link: () -> ComputerLink,
    private val deviceSync: () -> DeviceSync,
    private val screen: () -> ScreenCommands,
    private val isOwlApp: (String) -> Boolean,
    private val scope: CoroutineScope,
    private val appWidgets: () -> AppWidgets,
    private val activePage: () -> Int,
    private val services: () -> WidgetServices,
    private val agentsMayUsePhone: () -> Boolean,
    private val agentsMayText: () -> Boolean,
    private val agentsMayUseMcp: () -> Boolean,
) {
    private val mcp = PhoneMcp(BuildConfig.VERSION_NAME, ::android, ::act, ::sms, ::calls) { args -> withContext(Dispatchers.Default) { screen().run(args) } }

    private val inbox = File(proot.runtimeDir, "phone")
    private var observer: FileObserver? = null

    fun managed(): List<Managed> {
        val bin = File(proot.rootfs, "usr/local/bin")
        return listOf(
            Managed.asset(context, SCRIPT, File(bin, COMMAND), Policy.Owned, executable = true),
            // Agents told about `phone` in 0.20, and AGENTS.md files edited since, still call it that.
            Managed.text(File(bin, OLD_COMMAND), Policy.Owned, executable = true) {
                "#!/bin/sh\n# omalauncher: phone was the name of omalauncher until 0.20\nexec $COMMAND \"$@\"\n"
            },
        )
    }

    @AnyThread
    fun start() {
        if (observer != null) return
        inbox.mkdirs()
        inbox.listFiles()?.forEach { it.delete() }
        observer =
            object : FileObserver(inbox, CLOSE_WRITE or MOVED_TO) {
                override fun onEvent(
                    event: Int,
                    path: String?,
                ) {
                    if (path == null || !path.endsWith(".req") || '/' in path) return
                    val id = path.removeSuffix(".req")
                    runCatching { File(inbox, "$id.ack").createNewFile() }
                    scope.launch { receive(id) }
                }
            }.also { it.startWatching() }
    }

    private suspend fun receive(id: String) {
        val request = File(inbox, "$id.req")
        val args = withContext(Dispatchers.IO) { runCatching { request.readText() }.getOrNull().also { request.delete() } }?.removeSuffix("\u0000")?.split('\u0000') ?: return
        val reply =
            try {
                when (args[0]) {
                    "location" -> location()
                    "calendar" -> calendar(args.getOrNull(1))
                    "battery" -> battery()
                    "sms" -> sms(args.drop(1))
                    "calls" -> calls(args.getOrNull(1))
                    "environment" -> environment()
                    "steps" -> steps()
                    "share" -> share(args.drop(1).filter { it.isNotEmpty() })
                    "version" -> Answer.Ok(Obj(mapOf("version" to Str(BuildConfig.VERSION_NAME), "versionCode" to Num(BuildConfig.VERSION_CODE.toDouble()), "commands" to Lst(COMMANDS.map(::Str)))))
                    "notify" -> notify(args.drop(1))
                    "airpods" -> airpods(args.getOrNull(1)?.takeIf { it.isNotEmpty() }, args.getOrNull(2))
                    "folders" -> withContext(Dispatchers.IO) { folders() }
                    "ls" -> withContext(Dispatchers.IO) { ls(args.getOrNull(1).orEmpty()) }
                    "get" -> withContext(Dispatchers.IO) { get(args.drop(1)) }
                    "put" -> withContext(Dispatchers.IO) { put(args.drop(1)) }
                    "pick" -> pick(args.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: Proot.GUEST_DOWNLOADS)
                    "link" -> link().handle(args.drop(1), deviceSync(), linkPhone)
                    "devices" -> link().devices(args.drop(1), deviceSync())
                    "appwidgets" -> androidWidgets(args.drop(1).filter { it.isNotEmpty() })
                    "android" -> android(args.getOrNull(1).orEmpty())
                    "do" -> act(args.drop(1))
                    "mcp" -> if (!agentsMayUseMcp()) Answer.Denied(MCP_OFF) else mcp.handle(args.getOrNull(1).orEmpty())?.let { Answer.Ok(it) } ?: Answer.Ok(null)
                    "screen" -> withContext(Dispatchers.Default) { screen().run(args.drop(1)) }
                    "game" -> withContext(Dispatchers.Default) { gameCommand(args.drop(1)) }
                    else -> Answer.Usage("unknown command '${args[0]}'")
                }
            } catch (e: Exception) {
                Log.w(TAG, "phone ${args[0]} failed", e)
                Answer.Error("${args[0]} failed: ${e.message}")
            }
        val text = reply.text
        withContext(Dispatchers.IO) {
            if (File(inbox, "$id.ack").exists()) runCatching { writeAtomically(File(inbox, "$id.done"), (text + "\n").toByteArray()) }
        }
    }

    private suspend fun androidWidgets(args: List<String>): Answer {
        val widgets = appWidgets()
        return when (args.firstOrNull()) {
            null -> {
                val pm = context.packageManager
                val me = android.os.Process.myUserHandle()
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
                Answer.Ok(Lst(offered))
            }
            "placed" ->
                Answer.Ok(
                    Lst(
                        widgets.items.map {
                            Obj(mapOf("id" to Num(it.id.toDouble()), "provider" to Str(it.provider.flattenToShortString()), "page" to Num(it.page.toDouble())))
                        },
                    ),
                )
            "add" -> {
                val name = args.getOrNull(1) ?: return Answer.Usage("appwidgets add <provider> [page]")
                val page = args.getOrNull(2)?.let { it.toIntOrNull() ?: return Answer.Usage("page: a number") } ?: activePage()
                val all = withContext(Dispatchers.IO) { widgets.providers() }
                val wanted = android.content.ComponentName.unflattenFromString(name)
                val matches = if (wanted != null) all.filter { it.provider == wanted } else all.filter { it.provider.packageName == name }
                val info =
                    when (matches.size) {
                        0 -> return Answer.Error("no widget $name on this phone; omalauncher appwidgets lists them")
                        1 -> matches[0]
                        else -> return Answer.Usage("$name has ${matches.size} widgets; name one: " + matches.joinToString { it.provider.flattenToShortString() })
                    }
                val id = widgets.allocate()
                if (!widgets.bind(id, info)) {
                    widgets.discard(id)
                    return Answer.Denied(NO_BIND)
                }
                widgets.add(id, page)
                val placed = widgets.items.firstOrNull { it.id == id } ?: return Answer.Error("the widget couldn't be placed")
                Answer.Ok(Obj(mapOf("id" to Num(id.toDouble()), "page" to Num(placed.page.toDouble()))))
            }
            "remove" -> {
                val id = args.getOrNull(1)?.toIntOrNull() ?: return Answer.Usage("appwidgets remove <id>")
                val item = widgets.items.firstOrNull { it.id == id } ?: return Answer.Error("no Android widget $id on home")
                widgets.remove(item.key)
                Answer.Ok(null)
            }
            else -> Answer.Usage("appwidgets [placed | add <provider> [page] | remove <id>]")
        }
    }

    private suspend fun location(): Answer {
        if (!visible()) return Answer.Denied(NOT_IN_FRONT.format("location"))
        location.recheck()
        val v = location.updates().settle(LOCATION_MS) { !it.flag("granted") || it.flag("available") }
        if (!visible()) return Answer.Denied(NOT_IN_FRONT.format("location"))
        return when {
            v == null || !v.flag("granted") -> Answer.Denied(NOT_ALLOWED.format("location"))
            !v.flag("available") -> Answer.Error("no location yet; is location on?")
            else -> Answer.Ok(v.without("granted", "available"))
        }
    }

    private suspend fun calendar(days: String?): Answer {
        val n = if (days.isNullOrEmpty()) DAYS else days.toIntOrNull()?.takeIf { it in 1..MAX_DAYS } ?: return Answer.Usage("days: 1 to $MAX_DAYS")
        if (!visible()) return Answer.Denied(NOT_IN_FRONT.format("calendar"))
        val events = calendar.read(n, MAX_EVENTS) ?: return Answer.Denied(NOT_ALLOWED.format("calendar"))
        if (!visible()) return Answer.Denied(NOT_IN_FRONT.format("calendar"))
        return Answer.Ok(Lst(events))
    }

    private fun notify(args: List<String>): Answer {
        val parsed = parseNotify(args, isOwlApp)
        if (parsed is NotifyTarget.Fail) return parsed.answer
        val target = parsed as NotifyTarget.Ready
        val open =
            target.app?.let { OwlAppActivity.intent(context, it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                ?: Intent(context, MainActivity::class.java)
        val posted = context.postLinuxNotification(target.title, target.text, open)
        return if (posted) Answer.Ok(null) else Answer.Denied(NO_NOTIFICATIONS)
    }

    private suspend fun android(source: String): Answer {
        if (!agentsMayUsePhone()) return Answer.Denied(PHONE_OFF)
        val name = source.removePrefix("android.")
        if (name in PRIVATE && !agentsMayText()) return Answer.Denied(TEXTS_OFF)
        if (name !in PhoneGate.SOURCES) return Answer.Usage("android: one of ${PhoneGate.SOURCES.joinToString(", ")}")
        return read(name)?.let { Answer.Ok(it) } ?: Answer.Error("android.$name said nothing in ${SOURCE_MS / 1000} s")
    }

    private suspend fun read(name: String): Value? {
        val s = services()
        val now = withContext(Dispatchers.Main) { runCatching { s.android(name) }.getOrNull() }
        return now ?: s.androidUpdates(name)?.let { flow -> withTimeoutOrNull(SOURCE_MS) { flow.first() } }
    }

    internal val linkPhone: ComputerLink.Phone =
        object : ComputerLink.Phone {
            override suspend fun read(source: String) = this@PhoneBridge.read(source)

            override fun updates(source: String) = services().androidUpdates(source)

            override suspend fun act(
                who: String,
                words: List<String>,
            ) = perform("$who: ", words)
        }

    private suspend fun act(words: List<String>): Answer {
        if (!agentsMayUsePhone()) return Answer.Denied(PHONE_OFF)
        if (words.firstOrNull() in PRIVATE && !agentsMayText()) return Answer.Denied(TEXTS_OFF)
        return perform("", words)
    }

    private suspend fun perform(
        who: String,
        words: List<String>,
    ): Answer {
        val name = words.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return Answer.Usage("do: an action and its arguments, as a widget writes them")
        val args = words.drop(1).map(::argument)
        val gate = PhoneGate.gate(name, (args.firstOrNull() as? Str)?.v) ?: return Answer.Usage("do: $name${(args.firstOrNull() as? Str)?.let { " ${it.v}" }.orEmpty()} isn't one an agent may do; see omalauncher --help")
        if (name == "sms" && (args.firstOrNull() as? Str)?.v == "send") return text(who, words.getOrNull(2).orEmpty(), words.drop(3).joinToString(" "))
        if (gate == PhoneGate.Gate.Ask) allowed(who + name + "(" + args.joinToString(", ") { Json.write(it) ?: it.toString() } + ")")?.let { return it }
        withContext(Dispatchers.Main) { services().act(name, args) {} }
        return Answer.Ok(null)
    }

    private suspend fun allowed(what: String): Answer? =
        when (AgentAsk.ask(context, what, ASK_MS)) {
            null -> Answer.Denied(NO_NOTIFICATIONS)
            false -> Answer.Error("the user didn't allow it")
            true -> null
        }

    private suspend fun text(
        who: String,
        to: String,
        body: String,
    ): Answer {
        val number = PhoneSms.numberOf(to) ?: return Answer.Usage("sms send: <number> <text>; $to isn't a phone number (omalauncher android calls lists the contacts and theirs)")
        if (body.isBlank()) return Answer.Usage("sms send: <number> <text>")
        val sms = services().sms
        val name = withContext(Dispatchers.IO) { sms.nameOf(number) }
        allowed(who + context.getString(R.string.linux_ask_text, if (name == null) number else "$name ($number)", body))?.let { return it }
        val sent = withContext(Dispatchers.Main) { sms.deliver(number, body) }
        return Answer.Ok(Obj(mapOf("sent" to bool(sent), "opened" to bool(!sent))))
    }

    private suspend fun sms(args: List<String>): Answer {
        if (args.firstOrNull() == "send") return act(listOf("sms") + args)
        if (!agentsMayUsePhone()) return Answer.Denied(PHONE_OFF)
        if (!agentsMayText()) return Answer.Denied(TEXTS_OFF)
        if (!context.declares(Manifest.permission.READ_SMS)) return Answer.Denied(NO_PLAY_TEXTS)
        val n = limit(args.firstOrNull()) ?: return Answer.Usage("limit: 1 to $MOST_LISTED")
        val texts = withContext(Dispatchers.IO) { services().sms.texts(n) } ?: return Answer.Denied(NOT_ALLOWED.format("texts"))
        return Answer.Ok(Lst(texts))
    }

    private suspend fun calls(count: String?): Answer {
        if (!agentsMayUsePhone()) return Answer.Denied(PHONE_OFF)
        if (!agentsMayText()) return Answer.Denied(TEXTS_OFF)
        if (!context.declares(Manifest.permission.READ_CALL_LOG)) return Answer.Denied(NO_PLAY_CALLS)
        val n = limit(count) ?: return Answer.Usage("limit: 1 to $MOST_LISTED")
        val past = withContext(Dispatchers.IO) { services().calls.history(n) } ?: return Answer.Denied(NOT_ALLOWED.format("call log"))
        return Answer.Ok(Lst(past))
    }

    private fun limit(word: String?): Int? = if (word.isNullOrEmpty()) LISTED else word.toIntOrNull()?.takeIf { it in 1..MOST_LISTED }

    private suspend fun environment(): Answer {
        val v = withTimeoutOrNull(ENVIRONMENT_MS) { surroundings().updates().first() } ?: return Answer.Error("the sensors didn't answer")
        if ((v as Obj).fields.values.all { it == Null }) return Answer.Error("this phone has no air pressure, light, temperature or humidity sensor")
        return Answer.Ok(v)
    }

    private fun steps(): Answer {
        steps.recheck()
        val v = steps.now() as Obj
        return when {
            v.fields["available"] != bool(true) -> Answer.Error("no step counter: this phone has none, or this is the launcher from Google Play")
            v.fields["granted"] != bool(true) -> Answer.Denied(NOT_ALLOWED.format("physical activity"))
            v.fields["since"] == Null -> Answer.Error("no steps counted yet; the launcher counts from when it was allowed")
            else -> Answer.Ok(v.without("granted", "available"))
        }
    }

    private fun battery(): Answer {
        val saver = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val v = battery(context) as Obj
        return Answer.Ok(Obj(v.fields + ("saver" to bool(saver))))
    }

    /** Only files Linux sees, through the launcher's FileProvider, which can't reach the launcher's own. */
    private suspend fun share(paths: List<String>): Answer {
        if (paths.isEmpty()) return Answer.Usage("share: one or more files")
        val uris = ArrayList<Uri>()
        val mimes = HashSet<String>()
        for (path in paths) {
            val file = withContext(Dispatchers.IO) { proot.guestFile(path)?.takeIf { it.isFile } }
            val uri = file?.let { runCatching { FileProvider.getUriForFile(context, context.packageName + ".files", it) }.getOrNull() } ?: return Answer.Error("share: $path can't be handed to Android")
            uris += uri
            mimes += mimeOf(file.name) ?: "*/*"
        }
        val mime = mimes.singleOrNull() ?: mimes.map { it.substringBefore('/') }.toSet().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val send =
            if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }.setType(mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // The apps in the sheet read the uris through the clip, which the chooser passes on.
                .apply { clipData = ClipData.newUri(context.contentResolver, "", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } } }
        return try {
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
            Answer.Ok(null)
        } catch (e: ActivityNotFoundException) {
            Answer.Error("share: no app to share with")
        }
    }

    private fun folders(): Answer = Answer.Ok(Lst(folders.folders().map { Obj(mapOf("name" to Str(it.name))) }))

    private fun ls(path: String): Answer {
        if (path.isEmpty()) return folders()
        val doc = folders.find(path) ?: return noSuch(path)
        val docs = if (doc.isDir) folders.list(doc) else listOf(doc)
        return Answer.Ok(
            Lst(
                docs.map {
                    Obj(mapOf("name" to Str(it.name), "dir" to bool(it.isDir), "size" to Num(it.size.toDouble()), "modified" to Num((it.modified / 1000).toDouble())))
                },
            ),
        )
    }

    private fun get(args: List<String>): Answer {
        if (args.size < 2) return Answer.Usage("get: <folder>/<path>... <linux path>")
        val all = folders.folders()
        val docs = args.dropLast(1).map { folders.find(it, all) ?: return noSuch(it) }
        val dest = proot.guestFs.normalize(args.last())
        val destFile = proot.guestFile(dest) ?: return Answer.Error("get: $dest is out of Linux")
        val into = destFile.isDirectory
        if (docs.size > 1 && !into) return Answer.Usage("get: $dest isn't a folder")
        val written = ArrayList<Value>()
        for (doc in docs) {
            val (file, path) = if (into) File(destFile, doc.name) to proot.guestFs.child(dest, doc.name) else destFile to dest
            if (file.parentFile?.isDirectory != true) return Answer.Error("get: no folder ${dest.substringBeforeLast('/')}")
            folders.copyIn(doc, file)
            written += Str(path)
        }
        return Answer.Ok(Lst(written))
    }

    private fun put(args: List<String>): Answer {
        if (args.size < 2) return Answer.Usage("put: <linux path>... <folder>[/path]")
        val sources = args.dropLast(1).map { p -> (proot.guestFile(p)?.takeIf { it.exists() } ?: return Answer.Error("put: $p can't be read from Linux")) }
        val dest = args.last().trim('/')
        val all = folders.folders()
        val there = folders.find(dest, all)
        val written = ArrayList<Value>()
        if (there?.isDir == true) {
            for (src in sources) written += Str(folders.copyOut(src, there).path)
        } else {
            val parent = dest.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { folders.find(it, all) }
            if (sources.size > 1 || parent == null || !parent.isDir) return noSuch(dest)
            written += Str(folders.copyOut(sources[0], parent, dest.substringAfterLast('/')).path)
        }
        return Answer.Ok(Lst(written))
    }

    private suspend fun pick(dir: String): Answer {
        val into = withContext(Dispatchers.IO) { proot.guestFile(dir)?.takeIf { it.isDirectory || (dir == Proot.GUEST_DOWNLOADS && it.mkdirs()) } } ?: return Answer.Usage("pick: $dir isn't a folder")
        val picked = PickActivity.picked()
        try {
            context.startActivity(Intent(context, PickActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            return Answer.Error("pick: no file picker")
        }
        val uris = withTimeoutOrNull(PICK_MS) { picked.await() } ?: emptyList()
        if (uris.isEmpty()) return Answer.Error("nothing picked")
        val paths = withContext(Dispatchers.IO) { uris.map { Str(proot.guestFs.child(dir, folders.copyIn(it, into).name)) } }
        return Answer.Ok(Lst(paths))
    }

    private fun noSuch(path: String): Answer {
        val name = path.trim('/').substringBefore('/')
        return if (folders.folders().none { it.name == name }) {
            Answer.Denied("no phone folder '$name'; `omalauncher folders` lists them, and the launcher's settings (permissions) add one")
        } else {
            Answer.Error("no $path")
        }
    }

    private suspend fun airpods(
        word: String?,
        arg: String?,
    ): Answer {
        if (word != null && word !in CONTROLS) return Answer.Usage("airpods: one of ${CONTROLS.joinToString(", ")}")
        val pods = airpods()
        pods.recheck()
        if (!pods.supported) return Answer.Error("this phone can't link to AirPods (Android 16 QPR3 or later)")
        if (!pods.granted) return Answer.Denied(NOT_ALLOWED.format("Bluetooth"))
        if (!pods.enabled) return Answer.Error("Bluetooth is off")
        val updates = pods.updates()
        val v = updates.settle(AIRPODS_MS) { it.flag("connected") && (it.has("left") || it.has("right") || it.has("headset")) }
        if (v == null || !v.flag("connected")) return Answer.Error("no AirPods connected")
        if (word == null) return Answer.Ok(v.without("supported", "granted"))
        pods.control(word, arg?.takeIf { it.isNotEmpty() }?.let(::argument))
        // A listening mode comes back from the AirPods; the other settings stand as sent at once.
        val after = updates.settle(CONTROL_MS) { it != v } ?: v
        return Answer.Ok(after.without("supported", "granted"))
    }

    internal sealed class Answer(
        val text: String,
    ) {
        class Ok(
            value: Value?,
            val picture: ScreenShot? = null,
        ) : Answer("ok" + (value?.let { "\n" + (Json.write(it) ?: "null") } ?: ""))

        class OkJson(
            json: String,
        ) : Answer("ok\n$json")

        /** Nothing to say: exit code 1. */
        class Error(
            message: String,
        ) : Answer("error: $message")

        /** Wrong arguments: exit code 2. */
        class Usage(
            message: String,
        ) : Answer("usage: $message")

        /** Not allowed: exit code 3. */
        class Denied(
            message: String,
        ) : Answer("denied: $message")
    }

    private companion object {
        const val COMMAND = "omalauncher"
        const val OLD_COMMAND = "phone"
        const val SCRIPT = "$COMMAND.sh"
        val COMMANDS = listOf("location", "calendar", "sms", "calls", "airpods", "battery", "environment", "steps", "notify", "share", "folders", "ls", "get", "put", "pick", "devices", "screen", "game", "appwidgets", "android", "do", "mcp", "version")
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
        const val NOT_ALLOWED = "the launcher isn't allowed the %s; a widget that shows it asks, or Android's settings for the app"
        const val NOT_IN_FRONT = "no background %s: the launcher isn't on screen and nobody is talking to an agent; bring it, or a terminal in it, to the front and ask again"
        const val LOCATION_MS = 10_000L
        const val AIRPODS_MS = 12_000L
        const val CONTROL_MS = 2_000L
        const val ENVIRONMENT_MS = 3_000L
        /** Under the script's 2 minutes, so a picker left open says nothing was picked. */
        const val PICK_MS = 110_000L
        const val DAYS = 14
        const val MAX_DAYS = 366
        const val MAX_EVENTS = 1000
        val CONTROLS = Aap.MODES + listOf("next", "conversation", "oneBud", "earDetection", "adaptiveLevel")

        fun argument(text: String): Value =
            when (text) {
                "on" -> bool(true)
                "off" -> bool(false)
                else -> Json.parseOrText(text)
            }

        fun Value.flag(key: String) = ((this as? Obj)?.fields?.get(key) as? Bool)?.v == true

        fun Value.has(key: String) = (this as? Obj)?.fields?.get(key).let { it != null && it != Null && !(it is Num && it.v.isNaN()) }

        fun Value.without(vararg keys: String): Value = (this as? Obj)?.let { o -> Obj(o.fields - keys.toSet()) } ?: this

        suspend fun <T> Flow<T>.settle(
            ms: Long,
            done: (T) -> Boolean,
        ): T? {
            var last: T? = null
            return withTimeoutOrNull(ms) { onEach { last = it }.first(done) } ?: last
        }
    }
}

internal sealed class NotifyTarget {
    data class Ready(
        val app: String?,
        val title: String,
        val text: String?,
    ) : NotifyTarget()

    class Fail(
        val answer: PhoneBridge.Answer,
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
                if (raw.isNullOrBlank()) return NotifyTarget.Fail(PhoneBridge.Answer.Usage("notify: --app needs a file name"))
                if ('/' in raw || '\\' in raw || raw.startsWith(".")) return NotifyTarget.Fail(PhoneBridge.Answer.Usage("notify: invalid owl app '$raw'"))
                val name = if (raw.endsWith(".owl")) raw else "$raw.owl"
                name to args.drop(2)
            }
            "--" -> null to args.drop(1)
            else -> null to args
        }
    if (rest.size > 2) return NotifyTarget.Fail(PhoneBridge.Answer.Usage("notify: [--app <file>] <title> [text]"))
    val title = rest.getOrNull(0).orEmpty()
    if (title.isBlank()) return NotifyTarget.Fail(PhoneBridge.Answer.Usage("notify: a title"))
    if (app != null && !isOwlApp(app)) return NotifyTarget.Fail(PhoneBridge.Answer.Error("no such owl app: $app"))
    val text = rest.getOrNull(1)?.takeIf { it.isNotEmpty() }
    return NotifyTarget.Ready(app, title, text)
}
