package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import java.util.Base64

internal class PhoneMcp(
    private val version: String,
    private val read: suspend (String) -> PhoneBridge.Answer,
    private val act: suspend (List<String>) -> PhoneBridge.Answer,
    private val texts: suspend (List<String>) -> PhoneBridge.Answer,
    private val calls: suspend (String?) -> PhoneBridge.Answer,
    private val screen: suspend (List<String>) -> PhoneBridge.Answer = { PhoneBridge.Answer.Error(ScreenCommands.NOT_HERE) },
) {
    suspend fun handle(line: String): Value? {
        val request = runCatching { Json.parse(line) as? Obj }.getOrNull() ?: return error(Null, PARSE_ERROR, "not JSON-RPC")
        val f = request.fields
        val id = f["id"] ?: return null
        val params = f["params"] as? Obj
        return when ((f["method"] as? Str)?.v) {
            "initialize" -> result(id, initialize(params))
            "ping" -> result(id, Obj(emptyMap()))
            "tools/list" -> result(id, Obj(mapOf("tools" to Lst(TOOLS))))
            "tools/call" -> result(id, call(params))
            else -> error(id, NO_METHOD, "no method ${(f["method"] as? Str)?.v}")
        }
    }

    private fun initialize(params: Obj?): Value =
        Obj(
            mapOf(
                "protocolVersion" to (params?.fields?.get("protocolVersion") as? Str ?: Str(PROTOCOL)),
                "capabilities" to Obj(mapOf("tools" to Obj(emptyMap()))),
                "serverInfo" to Obj(mapOf("name" to Str("omalauncher-phone"), "version" to Str(version))),
                "instructions" to Str(INSTRUCTIONS),
            ),
        )

    private suspend fun call(params: Obj?): Value {
        val name = (params?.fields?.get("name") as? Str)?.v.orEmpty()
        val a = (params?.fields?.get("arguments") as? Obj)?.fields.orEmpty()

        fun text(key: String) = (a[key] as? Str)?.v
        val answer =
            when (name) {
                "phone_read" -> read(text("source").orEmpty())
                "phone_notifications" -> read("notifications")
                "phone_calendar" -> read("calendar")
                "phone_texts" -> texts(listOfNotNull(a["limit"]?.let(::word)))
                "phone_calls" -> calls(a["limit"]?.let(::word))
                "phone_do" -> act(listOf(text("action").orEmpty()) + ((a["args"] as? Lst)?.items.orEmpty().map(::word)))
                "phone_send_text" -> act(listOf("sms", "send", text("to").orEmpty(), text("text").orEmpty()))
                "phone_reply_notification" -> act(listOf("notification", "reply", text("key").orEmpty(), text("text").orEmpty()))
                "phone_notify" -> act(listOfNotNull("notify", text("title").orEmpty(), text("text")))
                "phone_screen" -> screen(emptyList()).let { if (it.text.contains(ScreenCommands.UNLISTED_MARK)) screen(listOf("shot")) else it }
                "phone_screen_act" -> screen(listOf(text("action").orEmpty()) + ((a["args"] as? Lst)?.items.orEmpty().map(::word)))
                "phone_task" -> screen(listOf("run", text("name").orEmpty()))
                else -> PhoneBridge.Answer.Usage("no tool $name")
            }
        return if (answer.text.startsWith("ok")) {
            content(answer.text.removePrefix("ok").removePrefix("\n").ifEmpty { "done" }, false, (answer as? PhoneBridge.Answer.Ok)?.picture)
        } else {
            content(answer.text.substringAfter(": "), true)
        }
    }

    private fun word(v: Value) = (v as? Str)?.v ?: Json.write(v) ?: ""

    private fun content(
        text: String,
        isError: Boolean,
        picture: ScreenShot? = null,
    ): Obj {
        val parts = listOf(Obj(mapOf("type" to Str("text"), "text" to Str(text)))) + listOfNotNull(picture?.let { Obj(mapOf("type" to Str("image"), "data" to Str(Base64.getEncoder().encodeToString(it.bytes)), "mimeType" to Str(it.mime))) })
        return Obj(mapOf("content" to Lst(parts), "isError" to Bool(isError)))
    }

    private fun result(
        id: Value,
        value: Value,
    ) = Obj(mapOf("jsonrpc" to Str("2.0"), "id" to id, "result" to value))

    private fun error(
        id: Value,
        code: Int,
        message: String,
    ) = Obj(mapOf("jsonrpc" to Str("2.0"), "id" to id, "error" to Obj(mapOf("code" to Num(code.toDouble()), "message" to Str(message)))))

    companion object {
        const val PROTOCOL = "2025-06-18"
        private const val PARSE_ERROR = -32700
        private const val NO_METHOD = -32601
        private const val INSTRUCTIONS =
            "The phone this Linux runs on. Read what it shows (notifications, calendar, texts, calls, media, battery...) and act on it as a " +
                "widget would. Sending a text, replying to or pressing a notification's button, clearing them all and calls wait for the " +
                "user's allow on the phone, up to two minutes: say what you're about to do first. Read only what the task needs."

        private fun prop(
            type: String,
            description: String,
        ): Value = Obj(mapOf("type" to Str(type), "description" to Str(description)))

        private fun tool(
            name: String,
            description: String,
            input: Value,
            readOnly: Boolean,
        ): Value =
            Obj(
                mapOf(
                    "name" to Str(name),
                    "description" to Str(description),
                    "inputSchema" to input,
                    "annotations" to Obj(mapOf("readOnlyHint" to Bool(readOnly))),
                ),
            )

        private val LIMIT = Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("limit" to prop("integer", "how many, 1 to 200; 20 unless given")))))

        private val NO_ARGS = Obj(mapOf("type" to Str("object"), "properties" to Obj(emptyMap())))

        val TOOLS: List<Value> =
            listOf(
                tool("phone_notifications", "The phone's notifications, newest first: key, app, package, title, text, time (Unix seconds) and actions.", NO_ARGS, true),
                tool("phone_calendar", "The phone's calendar for the next two weeks: events with title, calendar, start and end (Unix seconds), location.", NO_ARGS, true),
                tool("phone_texts", "The newest texts on the phone: id, thread, address, name, text, time (Unix seconds), outgoing, read.", LIMIT, true),
                tool("phone_calls", "Past calls, newest first: direction (in, out, missed), name, number, start (Unix seconds), duration.", LIMIT, true),
                tool(
                    "phone_read",
                    "Any of the phone's Android sources as JSON: ${PhoneGate.SOURCES.joinToString(", ")}.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("source" to Obj(mapOf("type" to Str("string"), "enum" to Lst(PhoneGate.SOURCES.map(::Str)))))), "required" to Lst(listOf(Str("source"))))),
                    true,
                ),
                tool(
                    "phone_send_text",
                    "Sends a text message from the phone. Waits for the user to allow it on the phone.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("to" to prop("string", "the phone number"), "text" to prop("string", "the message"))), "required" to Lst(listOf(Str("to"), Str("text"))))),
                    false,
                ),
                tool(
                    "phone_reply_notification",
                    "Replies to a notification that takes a reply (a chat message), by its key from phone_notifications. Waits for the user to allow it.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("key" to prop("string", "the notification's key"), "text" to prop("string", "the reply"))), "required" to Lst(listOf(Str("key"), Str("text"))))),
                    false,
                ),
                tool(
                    "phone_notify",
                    "Shows a notification on the phone, from this agent.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("title" to prop("string", "the title"), "text" to prop("string", "more, optional"))), "required" to Lst(listOf(Str("title"))))),
                    false,
                ),
                tool(
                    "phone_do",
                    "Does what a widget's handler does on the phone, by name and arguments: media [\"play\"], volume, torch [true], dnd [\"on\"], open [\"<package>\"], " +
                        "notification [\"dismiss\", key], calls [\"call\", number], calendar [\"open\"], copy [text], url [link]... Texts, replies, calls and clearing all wait for the user's allow.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("action" to prop("string", "the handler's name"), "args" to Obj(mapOf("type" to Str("array"), "description" to Str("its arguments, in order"))))), "required" to Lst(listOf(Str("action"))))),
                    false,
                ),
                tool(
                    "phone_screen",
                    "What's on the phone's screen now: the app in front and its nodes (id, role, text, label, bounds, click, edit, scroll...). Needs the launcher's screen access.",
                    NO_ARGS,
                    true,
                ),
                tool(
                    "phone_screen_act",
                    "Acts on the phone's screen like omalauncher screen: action open [app|link], tap [id | text], hold, type [text] or [id|label, text], fill, key [enter], scroll [down] or [to, text], " +
                        "swipe [x1, y1, x2, y2], drag [x1, y1, x2, y2] (picks something up and puts it down; a last \"hold\" presses until it comes loose), wait [text, seconds], back, home, recents, notifications, shot, do [step, step...] (several steps, each like \"tap Search\", in one go, returning the screen after the last, or its picture in a game or with a last step \"shot\": the quickest way); shot returns the picture itself, save [name] (keeps what was done since the last open as a task), tasks, forget [name], note [text] (keeps a note for the app in front, such as where a button is, that its listings and pictures carry from then on), notes, unnote [number]. " +
                        "The first tap or typing in an app waits for the user to allow that app.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("action" to prop("string", "the screen command"), "args" to Obj(mapOf("type" to Str("array"), "description" to Str("its arguments, in order"))))), "required" to Lst(listOf(Str("action"))))),
                    false,
                ),
                tool(
                    "phone_task",
                    "Runs a screen task saved with phone_screen_act save, without an agent: it stops and says at which step if the app looks different now.",
                    Obj(mapOf("type" to Str("object"), "properties" to Obj(mapOf("name" to prop("string", "the task's name"))), "required" to Lst(listOf(Str("name"))))),
                    false,
                ),
            )
    }
}
