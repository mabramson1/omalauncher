package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value

internal class PhoneMcp(
    private val version: String,
    private val read: suspend (String) -> PhoneBridge.Answer,
    private val act: suspend (List<String>) -> PhoneBridge.Answer,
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
                "phone_do" -> act(listOf(text("action").orEmpty()) + ((a["args"] as? Lst)?.items.orEmpty().map(::word)))
                "phone_send_text" -> act(listOf("sms", "send", text("to").orEmpty(), text("text").orEmpty()))
                "phone_reply_notification" -> act(listOf("notification", "reply", text("key").orEmpty(), text("text").orEmpty()))
                "phone_notify" -> act(listOfNotNull("notify", text("title").orEmpty(), text("text")))
                else -> PhoneBridge.Answer.Usage("no tool $name")
            }
        return if (answer is PhoneBridge.Answer.Ok) {
            content(answer.text.removePrefix("ok").removePrefix("\n").ifEmpty { "done" }, false)
        } else {
            content(answer.text.substringAfter(": "), true)
        }
    }

    private fun word(v: Value) = (v as? Str)?.v ?: Json.write(v) ?: ""

    private fun content(
        text: String,
        isError: Boolean,
    ) = Obj(mapOf("content" to Lst(listOf(Obj(mapOf("type" to Str("text"), "text" to Str(text))))), "isError" to Bool(isError)))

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

        private val NO_ARGS = Obj(mapOf("type" to Str("object"), "properties" to Obj(emptyMap())))

        val TOOLS: List<Value> =
            listOf(
                tool("phone_notifications", "The phone's notifications, newest first: key, app, package, title, text, time (Unix seconds) and actions.", NO_ARGS, true),
                tool("phone_calendar", "The phone's calendar for the next two weeks: events with title, calendar, start and end (Unix seconds), location.", NO_ARGS, true),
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
            )
    }
}
