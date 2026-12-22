package dev.omalauncher.voice

import org.json.JSONArray
import org.json.JSONObject

sealed interface LiveEvent {
    data object Ready : LiveEvent

    data class Audio(
        val base64: String,
    ) : LiveEvent

    data object Interrupted : LiveEvent

    data object TurnDone : LiveEvent

    data class Heard(
        val text: String,
    ) : LiveEvent

    data class Said(
        val text: String,
    ) : LiveEvent

    data class Call(
        val id: String,
        val name: String,
        val args: JSONObject,
    ) : LiveEvent

    data class Cancelled(
        val ids: List<String>,
    ) : LiveEvent

    data object GoingAway : LiveEvent

    data class Resumable(
        val handle: String,
    ) : LiveEvent
}

object LiveProtocol {
    const val ENDPOINT = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    const val MODEL = "gemini-live-1"
    const val FALLBACK_MODEL = "gemini-4-live"
    const val IN_RATE = 16_000
    const val OUT_RATE = 24_000

    const val TOKEN_ENDPOINT = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContentConstrained"
    const val MODELS = "https://generativelanguage.googleapis.com/v1beta/models/"

    fun errorOf(body: String): String? = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }

    fun cost(
        listenedMs: Long,
        frames: Long,
        spokeMs: Long,
    ): Double = listenedMs / 60_000.0 * AUDIO_IN_PER_MINUTE + frames / 60.0 * VIDEO_PER_MINUTE + spokeMs / 60_000.0 * AUDIO_OUT_PER_MINUTE

    private const val AUDIO_IN_PER_MINUTE = 0.005
    private const val VIDEO_PER_MINUTE = 0.015
    private const val AUDIO_OUT_PER_MINUTE = 0.018

    const val TOKENS = "https://generativelanguage.googleapis.com/v1alpha/auth_tokens"

    fun withoutSecrets(message: String): String = message.replace(SECRET, "$1=…")

    private val SECRET = Regex("\\b(key|access_token)=[^&\\s]+")

    fun url(key: String) = "$ENDPOINT?key=" + java.net.URLEncoder.encode(key, "UTF-8")

    fun tokenUrl(token: String) = "$TOKEN_ENDPOINT?access_token=" + java.net.URLEncoder.encode(token, "UTF-8")

    fun tokenRequest(nowMs: Long): String =
        JSONObject()
            .put("uses", 1)
            .put("expireTime", java.time.Instant.ofEpochMilli(nowMs + TOKEN_LIFE_MS).toString())
            .put("newSessionExpireTime", java.time.Instant.ofEpochMilli(nowMs + TOKEN_START_MS).toString())
            .toString()

    fun tokenName(response: String): String? = runCatching { JSONObject(response).optString("name") }.getOrNull()?.takeIf { it.isNotBlank() }

    private const val TOKEN_LIFE_MS = 30 * 60_000L
    private const val TOKEN_START_MS = 60_000L

    fun setup(
        model: String,
        instruction: String,
        handle: String?,
        voice: String? = null,
        language: String? = null,
        plain: Boolean = false,
        extras: Set<String> = emptySet(),
    ): String {
        val generation = JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
        if (voice != null || language != null) {
            val speech = JSONObject()
            voice?.let { speech.put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", it))) }
            language?.let { speech.put("languageCode", it) }
            generation.put("speechConfig", speech)
        }
        val setup =
            JSONObject()
                .put("model", "models/$model")
                .put("generationConfig", generation)
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction))))
                .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", tools(plain, extras))))
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
                .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
                .put("sessionResumption", JSONObject().apply { handle?.let { put("handle", it) } })
        if (!plain) setup.put("realtimeInputConfig", JSONObject().put("automaticActivityDetection", JSONObject().put("silenceDurationMs", SILENCE_MS)))
        return JSONObject().put("setup", setup).toString()
    }

    private const val SILENCE_MS = 500

    fun audio(base64: String) = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject().put("data", base64).put("mimeType", "audio/pcm;rate=$IN_RATE"))).toString()

    fun frame(base64: String) = JSONObject().put("realtimeInput", JSONObject().put("video", JSONObject().put("data", base64).put("mimeType", "image/jpeg"))).toString()

    fun audioPaused() = JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true)).toString()

    fun text(text: String) = JSONObject().put("realtimeInput", JSONObject().put("text", text)).toString()

    fun answer(
        id: String,
        name: String,
        response: JSONObject,
    ) = JSONObject().put("toolResponse", JSONObject().put("functionResponses", JSONArray().put(JSONObject().put("id", id).put("name", name).put("response", response)))).toString()

    fun read(message: String): List<LiveEvent> {
        val o = runCatching { JSONObject(message) }.getOrNull() ?: return emptyList()
        val out = ArrayList<LiveEvent>()
        if (o.has("setupComplete")) out += LiveEvent.Ready
        o.optJSONObject("serverContent")?.let { c ->
            c.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { out += LiveEvent.Heard(it) }
            c.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val data = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    if (data.optString("mimeType").startsWith("audio/")) data.optString("data").takeIf { it.isNotEmpty() }?.let { out += LiveEvent.Audio(it) }
                }
            }
            c.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { out += LiveEvent.Said(it) }
            if (c.optBoolean("interrupted")) out += LiveEvent.Interrupted
            if (c.optBoolean("turnComplete")) out += LiveEvent.TurnDone
        }
        o.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                out += LiveEvent.Call(call.optString("id"), call.optString("name"), call.optJSONObject("args") ?: JSONObject())
            }
        }
        o.optJSONObject("toolCallCancellation")?.optJSONArray("ids")?.let { ids -> out += LiveEvent.Cancelled((0 until ids.length()).map(ids::optString)) }
        if (o.has("goAway")) out += LiveEvent.GoingAway
        o.optJSONObject("sessionResumptionUpdate")?.let { u -> if (u.optBoolean("resumable")) u.optString("newHandle").takeIf { it.isNotEmpty() }?.let { out += LiveEvent.Resumable(it) } }
        return out
    }

    const val AUTOPILOT = "autopilot"
    const val THINK = "think"
    const val DO_IT = "do_it"

    private fun tools(
        plain: Boolean,
        extras: Set<String>,
    ): JSONArray {
        fun text(about: String) = JSONObject().put("type", "STRING").put("description", about)

        fun flag(about: String) = JSONObject().put("type", "BOOLEAN").put("description", about)

        fun shape(
            properties: Map<String, JSONObject>,
            required: List<String>,
        ): JSONObject {
            val all = JSONObject()
            for ((name, p) in properties) all.put(name, p)
            return JSONObject().put("type", "OBJECT").put("properties", all).also { if (required.isNotEmpty()) it.put("required", JSONArray(required)) }
        }

        fun fn(
            name: String,
            description: String,
            properties: Map<String, JSONObject> = emptyMap(),
            required: List<String> = emptyList(),
        ): JSONObject =
            JSONObject().put("name", name).put("description", description).put("parameters", shape(properties, required)).also {
                if (!plain) it.put("behavior", "BLOCKING")
            }

        val target = text("What to act on: a number in [brackets] from the screen's listing, a button's exact text, x y in pixels, or percentages like \"50% 30%\"")
        val confirmed = flag("True only after the user said yes to this sensitive step")
        val mark = shape(mapOf("shape" to text("circle, box, arrow, underline or text"), "target" to target, "to" to text("For an arrow, what it points to; it starts at target"), "label" to text("A few words by it")), listOf("target"))
        val tools = JSONArray()
        if (AUTOPILOT in extras) {
            val rule = shape(mapOf("when" to text("What to watch for: a button's text, or in an app that lists nothing its place such as \"50% 85%\", which it then knows by how it looks right now"), "do" to text("The one step to do then, such as \"back\" or \"scroll down\"; without it, it taps what it saw")), listOf("when"))
            tools.put(
                fn(
                    AUTOPILOT,
                    "Let the phone do something repetitive by itself, several times a second, in any app or game, while you and the user go on talking: skip every ad, go through pages of next, press a game's button each time it's back, refresh until something shows. It does the first rule that fits, over and over, and you get a message when it ends.",
                    mapOf(
                        "rules" to JSONObject().put("type", "ARRAY").put("items", rule).put("description", "1 to 6 rules, the most important first"),
                        "until" to text("Stop once the screen shows this text, optional"),
                        "times" to JSONObject().put("type", "INTEGER").put("description", "Stop after this many, optional"),
                        "minutes" to JSONObject().put("type", "NUMBER").put("description", "At most this long, 5 unless given, 60 at most"),
                        "stop" to flag("True to turn it off; nothing else is needed then"),
                    ),
                ),
            )
        }
        if (DO_IT in extras) {
            tools.put(
                fn(
                    DO_IT,
                    "Have the phone's fast hands do something that takes more than one tap, in any app: they look at the screen and act several times quicker than you can, while you and the user go on talking. You get a message when it's done, stuck, or needs an answer. They ask the user by themselves before anything is sent, paid or deleted.",
                    mapOf("goal" to text("Everything to do, in one or two sentences, with every name, text and choice it needs, such as: in Maps, find the closest open pharmacy and start walking directions"), "stop" to flag("True to stop what they're doing; no goal is needed then")),
                ),
            )
        }
        if (THINK in extras) {
            tools.put(
                fn(
                    THINK,
                    "Ask a slower, smarter AI on the user's own subscription to work something out in the background: hard questions, comparing options, planning, writing something long, research on the web. You get its answer as a message by itself, often after a minute; say you're looking into it and go on.",
                    mapOf("question" to text("The whole question, with everything it needs to know"), "with_screen" to flag("Send it the texts on the screen too")),
                    listOf("question"),
                ),
            )
        }
        return tools
            .put(fn("read_screen", "What's on the screen now: buttons, fields and texts, numbered. Every other tool already answers with this, so use it only when the user changed the screen."))
            .put(fn("tap", "Tap something on the screen.", mapOf("target" to target, "confirmed" to confirmed), listOf("target")))
            .put(fn("type_text", "Type into the focused field, or into target.", mapOf("text" to text("What to type"), "target" to text("The field to type into, optional"), "replace" to flag("Replace what the field holds"), "enter" to flag("Press enter after"), "confirmed" to confirmed), listOf("text")))
            .put(fn("steps", "Several steps in one go, much faster than one at a time: use it whenever you know the next steps, and for every tap of a move in a game. It stops at the first that doesn't work.", mapOf("steps" to JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING")).put("description", "Commands in order, such as open Maps, tap Search, type \"pizza near me\", key enter, wait Directions, scroll down, scroll to Privacy, tap 50% 85%, hold 4, swipe 500 1500 500 500, back, home. Quote texts with spaces."), "confirmed" to confirmed), listOf("steps")))
            .put(fn("scroll", "Scroll the screen.", mapOf("direction" to text("up, down, left or right")), listOf("direction")))
            .put(fn("go", "Go back, home, to recent apps, or open notifications.", mapOf("place" to text("back, home, recents or notifications")), listOf("place")))
            .put(fn("open_app", "Open an app by its name, or a link such as https://…, geo:… or tel:….", mapOf("name" to text("The app's name or the link")), listOf("name")))
            .put(fn("wait_for", "Wait until the screen shows a text, such as after something loads.", mapOf("text" to text("The text to wait for"), "seconds" to JSONObject().put("type", "INTEGER").put("description", "At most this long, 5 unless given")), listOf("text")))
            .put(fn("draw", "Draw on the user's screen to show them something, without tapping: circles, boxes, arrows, underlines and labels. It replaces what was drawn; an empty list clears it.", mapOf("marks" to JSONObject().put("type", "ARRAY").put("items", mark).put("description", "What to draw")), listOf("marks")))
            .put(fn("screen", "Any other omalauncher screen command, such as \"zoom in\", \"set 4 70\", \"note <text>\", \"save <name>\" or \"run <name>\".", mapOf("command" to text("The command's words after omalauncher screen"), "confirmed" to confirmed), listOf("command")))
            .put(fn("game", "The launcher's game solvers, such as \"balatro AS KS QS JS 10S joker=the_duo\": scores every play and says the best.", mapOf("command" to text("The words after omalauncher game")), listOf("command")))
    }
}
