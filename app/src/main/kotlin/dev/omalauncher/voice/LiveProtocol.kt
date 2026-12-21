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
                .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", tools())))
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
                .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
                .put("sessionResumption", JSONObject().apply { handle?.let { put("handle", it) } })
        return JSONObject().put("setup", setup).toString()
    }

    fun audio(base64: String) = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject().put("data", base64).put("mimeType", "audio/pcm;rate=$IN_RATE"))).toString()

    fun frame(base64: String) = JSONObject().put("realtimeInput", JSONObject().put("video", JSONObject().put("data", base64).put("mimeType", "image/jpeg"))).toString()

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

    private fun tools(): JSONArray {
        fun fn(
            name: String,
            description: String,
            vararg params: Triple<String, String, String>,
            required: List<String> = emptyList(),
        ): JSONObject {
            val properties = JSONObject()
            for ((p, type, about) in params) properties.put(p, JSONObject().put("type", type).put("description", about))
            val schema = JSONObject().put("type", "OBJECT").put("properties", properties)
            if (required.isNotEmpty()) schema.put("required", JSONArray(required))
            return JSONObject().put("name", name).put("description", description).put("parameters", schema)
        }
        val target = Triple("target", "STRING", "What to act on: a number from read_screen, a button's exact text, x y in pixels, or percentages like \"50% 30%\"")
        val confirmed = Triple("confirmed", "BOOLEAN", "True only after the user said yes out loud to this sensitive step")
        return JSONArray()
            .put(fn("read_screen", "The buttons, fields and texts on the screen now, numbered, with their places. Use it to act exactly."))
            .put(fn("tap", "Tap something on the screen.", target, confirmed, required = listOf("target")))
            .put(fn("type_text", "Type into the focused field, or into target first.", Triple("text", "STRING", "What to type"), Triple("target", "STRING", "The field to type into, optional"), Triple("enter", "BOOLEAN", "Press enter after"), confirmed, required = listOf("text")))
            .put(fn("scroll", "Scroll the screen.", Triple("direction", "STRING", "up, down, left or right"), required = listOf("direction")))
            .put(fn("go", "Go back, home, to recent apps, or open notifications.", Triple("place", "STRING", "back, home, recents or notifications"), required = listOf("place")))
            .put(fn("open_app", "Open an app by its name.", Triple("name", "STRING", "The app's name"), required = listOf("name")))
            .put(fn("highlight", "Point at something on the screen with a ring and a label, without tapping it, such as when the user asks where to tap.", target, Triple("label", "STRING", "A few words to show by it"), required = listOf("target")))
            .put(fn("screen", "Any other omalauncher screen command, such as \"hold 4\", \"swipe 500 1500 500 500\" or \"do 'tap 3' 'tap 7'\".", Triple("command", "STRING", "The command's words after omalauncher screen"), confirmed, required = listOf("command")))
            .put(fn("game", "The launcher's game solvers, such as \"balatro AS KS QS JS 10S joker=the_duo\": scores every play and says the best.", Triple("command", "STRING", "The words after omalauncher game"), required = listOf("command")))
    }
}
