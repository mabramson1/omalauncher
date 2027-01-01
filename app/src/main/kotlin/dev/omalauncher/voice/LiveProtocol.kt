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

    data class Used(
        val dollars: Double,
        val context: Long,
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
        oma: Boolean = false,
        background: Boolean = false,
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
                .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", tools(plain, oma, background))))
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
                .put("contextWindowCompression", if (plain) JSONObject().put("slidingWindow", JSONObject()) else JSONObject().put("triggerTokens", MOST_CONTEXT).put("slidingWindow", JSONObject().put("targetTokens", KEPT_CONTEXT)))
                .put("sessionResumption", JSONObject().apply { handle?.let { put("handle", it) } })
        if (!plain) setup.put("realtimeInputConfig", JSONObject().put("automaticActivityDetection", JSONObject().put("silenceDurationMs", SILENCE_MS)))
        return JSONObject().put("setup", setup).toString()
    }

    private const val SILENCE_MS = 900
    private const val MOST_CONTEXT = 12_000
    private const val KEPT_CONTEXT = 5_000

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
        o.optJSONObject("usageMetadata")?.let { out.add(0, used(it)) }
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

    private fun used(u: JSONObject): LiveEvent.Used {
        fun parts(name: String): Map<String, Long> {
            val all = u.optJSONArray(name) ?: return emptyMap()
            return (0 until all.length()).mapNotNull(all::optJSONObject).groupBy { it.optString("modality").uppercase() }.mapValues { (_, l) -> l.sumOf { it.optLong("tokenCount") } }
        }

        fun price(
            parts: Map<String, Long>,
            total: Long,
            prices: Map<String, Double>,
            other: Double,
        ): Double = parts.entries.sumOf { (kind, n) -> n * (prices[kind] ?: other) } + (total - parts.values.sum()).coerceAtLeast(0) * other
        val prompt = parts("promptTokensDetails")
        val cached = parts("cacheTokensDetails")
        val total = maxOf(u.optLong("promptTokenCount"), prompt.values.sum())
        val fresh = prompt.mapValues { (kind, n) -> (n - (cached[kind] ?: 0)).coerceAtLeast(0) }
        val kept = maxOf(u.optLong("cachedContentTokenCount"), cached.values.sum()).coerceAtMost(total)
        val dollars =
            price(fresh, (total - kept).coerceAtLeast(0), IN_PRICES, IN_PRICES.getValue("TEXT")) +
                price(cached, kept, CACHED_PRICES, CACHED_PRICES.getValue("TEXT")) +
                price(parts("toolUsePromptTokensDetails"), u.optLong("toolUsePromptTokenCount"), IN_PRICES, IN_PRICES.getValue("TEXT")) +
                price(parts("responseTokensDetails"), u.optLong("responseTokenCount"), OUT_PRICES, OUT_PRICES.getValue("AUDIO")) +
                u.optLong("thoughtsTokenCount") * OUT_PRICES.getValue("TEXT")
        return LiveEvent.Used(dollars / 1e6, total)
    }

    private val IN_PRICES = mapOf("TEXT" to 0.75, "AUDIO" to 3.0, "IMAGE" to 1.0, "VIDEO" to 1.0)
    private val CACHED_PRICES = mapOf("TEXT" to 0.0375, "AUDIO" to 0.15, "IMAGE" to 0.05, "VIDEO" to 0.05)
    private val OUT_PRICES = mapOf("TEXT" to 4.5, "AUDIO" to 12.0)

    const val DO_IT = "do_it"
    const val ASK_OMA = "ask_oma"
    const val LOOK_UP = "look_up"
    const val SEARCH_WEB = "search_web"

    private fun tools(
        plain: Boolean,
        oma: Boolean,
        background: Boolean,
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

        val target = text("What to act on: a number in [brackets] from the screen's listing, a button's exact text, or a place as x y, each from 0 to 1000 across and down the screen, such as 500 300")
        val confirmed = flag("True when the user already said yes to it")
        val mark = shape(mapOf("shape" to text("circle, box, arrow, underline or text"), "target" to target, "to" to text("For an arrow, what it points to; it starts at target"), "label" to text("A few words by it")), listOf("target"))
        val tools = JSONArray()
        tools.put(
            fn(
                DO_IT,
                "Have the phone's fast hands do anything that takes more than one tap, in any app or game: they look at the screen and act several times quicker than you can, while you and the user go on talking. You get a message when it's done, stuck, or needs an answer. They ask the user by themselves before anything is sent, paid or deleted.",
                mapOf("goal" to text("Everything to do, in one or two sentences, with every name, text and choice it needs, such as: in Maps, find the closest open pharmacy and start walking directions"), "stop" to flag("True to stop what they're doing; no goal is needed then")) +
                    if (background) mapOf("background" to flag("True when the user wants it done in the background, or while they use the phone for something else: it's then done on a hidden screen, not on theirs. Never true unless they say so")) else emptyMap(),
            ),
        )
        if (oma) {
            tools.put(
                fn(
                    ASK_OMA,
                    "Pass something on to Oma, the user's own AI agent on this phone (such as Claude or Codex). Use it when they ask for Oma or for that agent by name, and for long work away from the screen: research, writing, code, files, widgets, reminders, schedules, hard questions you can't answer well. It ends this conversation at once and Oma answers instead, so say nothing before it. Never use it for what can be done on the screen.",
                    mapOf("request" to text("Everything Oma needs to know to do it, in the user's words where you can; empty if they only want to talk to Oma")),
                ),
            )
        }
        return tools
            .put(fn(SEARCH_WEB, "Search the web with Google without leaving the screen, for what changes or what you aren't sure of: news, scores, prices, opening hours, the weather, facts. It answers in a sentence or two.", mapOf("question" to text("The whole question, with the names, place and date it needs")), listOf("question")))
            .put(fn(LOOK_UP, "Search the user's own calendar with its notes, a year back and a year ahead, and their notifications and text messages on the phone, all at once and without leaving the screen. It also says what time it is and what's next in the calendar.", mapOf("words" to text("Three to six single words that the entry most likely has, other words for the same thing among them, such as hotel checkout stay reservation")), listOf("words")))
            .put(fn("read_screen", "What's on the screen now: buttons, fields and texts, numbered. Every other tool already answers with this, so use it only when the user changed the screen."))
            .put(fn("tap", "Tap something on the screen.", mapOf("target" to target, "confirmed" to confirmed), listOf("target")))
            .put(fn("type_text", "Type into the focused field, or into target.", mapOf("text" to text("What to type"), "target" to text("The field to type into, optional"), "replace" to flag("Replace what the field holds"), "enter" to flag("Press enter after"), "confirmed" to confirmed), listOf("text")))
            .put(fn("steps", "Several steps in one go, much faster than one at a time: for when the fast hands are stuck and you can see the way. It stops at the first that doesn't work.", mapOf("steps" to JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING")).put("description", "Commands in order, such as open Maps, tap Search, type \"pizza near me\", key enter, wait Directions, scroll down, scroll to Privacy, tap 500 850, hold 4, swipe 500 700 500 300, drag 200 400 800 400 to carry something, zoom in, set 4 70 for a slider, run <name> for a saved task, back, home. Quote texts with spaces."), "confirmed" to confirmed), listOf("steps")))
            .put(fn("scroll", "Scroll the screen.", mapOf("direction" to text("up, down, left or right")), listOf("direction")))
            .put(fn("go", "Go back, home, to recent apps, or open notifications.", mapOf("place" to text("back, home, recents or notifications")), listOf("place")))
            .put(fn("open_app", "Open an app by its name, or a link such as https://…, geo:… or tel:….", mapOf("name" to text("The app's name or the link")), listOf("name")))
            .put(fn("draw", "Draw on the user's screen to show them something, without tapping: circles, boxes, arrows, underlines and labels. It replaces what was drawn; an empty list clears it.", mapOf("marks" to JSONObject().put("type", "ARRAY").put("items", mark).put("description", "What to draw")), listOf("marks")))
    }
}
