package dev.omalauncher.voice

import dev.omalauncher.linux.Proot
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

private val sped = ConcurrentHashMap<String, Pair<String, String>>()

/**
 * ACP, the Agent Client Protocol: JSON-RPC on stdio. session/update notifications carry the reply and tool calls,
 * session/request_permission asks before a tool, elicitation/create asks the user a question (Hermes's clarify
 * tool), session/load continues a conversation. ACP has no system prompt.
 */
class AcpLink(
    write: (String) -> Unit,
    private val serve: String,
    private val cwd: String = Proot.GUEST_HOME,
    private val interjects: Boolean = false,
) : RpcLink(write, jsonrpc = true) {
    override val hearsWhileWorking get() = interjects

    private var session: String? = null
    private var loading = false
    private var primed = false
    private var interjections = 0
    private val interjecting = HashMap<String, String>()
    private var ownTurn = false
    private val asked = HashMap<String, Pair<Any, JSONArray>>()

    /** ACP lets a permission request leave out what the tool call's updates already said. */
    private val toolCalls = HashMap<String, JSONObject>()

    override fun command(resume: String?) = "exec $serve"

    override fun open(resume: String?): List<LinkEvent> {
        session = resume
        primed = resume != null
        val fs = json("readTextFile" to false, "writeTextFile" to false)
        // Forms, for questions: without them Hermes asks as a permission request, its choices as "allow" options.
        val capabilities = json("fs" to fs, "terminal" to false, "elicitation" to json("form" to JSONObject()))
        call("initialize", json("protocolVersion" to 1, "clientCapabilities" to capabilities)) { result, error ->
            if (error != null) return@call listOf(LinkEvent.Failed(reason(error)))
            takesImages = result?.optJSONObject("agentCapabilities")?.optJSONObject("promptCapabilities")?.optBoolean("image") == true
            val id = session
            if (id != null) {
                loading = true
                call("session/load", json("sessionId" to id, "cwd" to cwd, "mcpServers" to JSONArray())) { result, e ->
                    if (e == null) speedUp(result)
                    loaded(e)
                }
            } else {
                newSession()
            }
            emptyList()
        }
        return emptyList()
    }

    private fun newSession() {
        call("session/new", json("cwd" to cwd, "mcpServers" to JSONArray())) { result, error ->
            val id = result?.optString("sessionId")?.takeIf { it.isNotEmpty() }
            if (id == null) return@call listOf(LinkEvent.Failed(error?.let(::reason).orEmpty()))
            session = id
            speedUp(result)
            listOf(LinkEvent.Session(id)) + becomeReady()
        }
    }

    private var offered: JSONObject? = null

    override fun retune(quick: Boolean) {
        if (quick == fast) return
        fast = quick
        val id = session ?: return
        if (quick) return speedUp(offered)
        val options = offered?.optJSONArray("configOptions")?.objects().orEmpty()
        for (key in sped.keys.filter { it.startsWith("$serve/") }) {
            val (_, before) = sped.remove(key) ?: continue
            val name = key.removePrefix("$serve/")
            if (name == "model" && options.none { it.optString("id") == name }) setModel(id, before) else setOption(id, options.firstOrNull { it.optString("id") == name } ?: json("id" to name), before)
        }
    }

    private fun setOption(
        session: String,
        option: JSONObject,
        value: String,
    ) = call("session/set_config_option", json("sessionId" to session, "configId" to option.optString("id"), "value" to value)) { _, error ->
        if (error == null && option.optString("category") == "model") model = value
        emptyList()
    }

    private fun setModel(
        session: String,
        value: String,
    ) = call("session/set_model", json("sessionId" to session, "modelId" to value)) { _, error ->
        if (error == null) model = value
        emptyList()
    }

    private fun speedUp(result: JSONObject?) {
        val id = session ?: return
        if (result == null) return
        offered = result
        val options = result.optJSONArray("configOptions")?.objects().orEmpty()
        model = options.firstOrNull { it.optString("category") == "model" }?.optString("currentValue") ?: result.optJSONObject("models")?.optString("currentModelId")
        if (!fast) {
            for (o in options) {
                val key = serve + "/" + o.optString("id")
                val (quick, before) = sped.remove(key) ?: continue
                if (o.optString("currentValue") == quick) setOption(id, o, before)
            }
            val models = result.optJSONObject("models") ?: return
            val (quick, before) = sped.remove("$serve/model") ?: return
            if (models.optString("currentModelId") == quick) setModel(id, before)
            return
        }
        val chosen =
            listOfNotNull(
                options.firstOrNull { it.optString("category") == "thought_level" }?.let { o -> o to choices(o).firstOrNull { it.optString("value").equals(BASE_EFFORT, ignoreCase = true) } },
                options.firstOrNull { it.optString("category") == "model" }?.let { o -> o to FastModels.best(choices(o), "value", "name") },
            ).filter { it.second != null }
        for ((option, value) in chosen) {
            val quick = value!!.optString("value")
            val current = option.optString("currentValue")
            if (current == quick) continue
            sped[serve + "/" + option.optString("id")] = quick to current
            setOption(id, option, quick)
        }
        if (chosen.any { it.first.optString("category") == "model" }) return
        val models = result.optJSONObject("models") ?: return
        val best = FastModels.best(models.optJSONArray("availableModels")?.objects().orEmpty(), "modelId", "name") ?: return
        val current = models.optString("currentModelId")
        if (current == best.optString("modelId")) return
        sped["$serve/model"] = best.optString("modelId") to current
        setModel(id, best.optString("modelId"))
    }

    private fun choices(option: JSONObject): List<JSONObject> =
        option.optJSONArray("options")?.objects().orEmpty().flatMap { o -> o.optJSONArray("options")?.objects() ?: listOf(o) }

    private fun loaded(error: JSONObject?): List<LinkEvent> {
        loading = false
        if (error == null) return becomeReady()
        session = null
        primed = false
        newSession()
        return listOf(LinkEvent.ResumeFailed)
    }

    private var takesImages = false

    override val sees get() = takesImages

    override fun startTurn(
        text: String,
        images: List<LinkImage>,
    ) {
        val said = if (primed) text else "($VOICE_PROMPT)\n\n$text"
        primed = true
        toolCalls.clear()
        val prompt = JSONArray()
        if (takesImages) for (i in images) prompt.put(json("type" to "image", "mimeType" to i.mime, "data" to i.base64))
        prompt.put(json("type" to "text", "text" to said))
        call("session/prompt", json("sessionId" to session, "prompt" to prompt)) { result, error ->
            withdrawAll() + finished(LinkEvent.Done(error = error?.let(::reason), cancelled = result?.optString("stopReason") == "cancelled"))
        }
    }

    override fun interject(text: String): Boolean {
        if (!interjects) return false
        val id = "i${++interjections}"
        interjecting[id] = text
        call("_x.ai/interject", json("sessionId" to session, "text" to text, "interjectionId" to id)) { _, error ->
            val waiting = interjecting.remove(id)
            when {
                waiting == null -> emptyList()
                error != null -> {
                    enqueue(waiting)
                    emptyList()
                }
                inFlight -> listOf(LinkEvent.Folded)
                else -> {
                    startedItself()
                    ownTurn = true
                    emptyList()
                }
            }
        }
        return true
    }

    private fun grokTurnEnded(u: JSONObject): List<LinkEvent> {
        if (!ownTurn || u.optString("sessionUpdate") != "turn_completed" || !u.optString("prompt_id").startsWith("interject-fallback")) return emptyList()
        ownTurn = false
        return withdrawAll() + finished(LinkEvent.Done(cancelled = u.optString("stop_reason") == "cancelled"))
    }

    override fun cancel() {
        dropQueued()
        interjecting.clear()
        session?.let { notify("session/cancel", json("sessionId" to it)) }
        withdrawAll()
    }

    private fun withdrawAll() = asked.keys.toList().flatMap(::withdraw) + withdrawQuestions()

    private fun withdraw(id: String): List<LinkEvent> {
        val (rpcId, _) = asked.remove(id) ?: return withdrawQuestion(id)
        reply(rpcId, CANCELLED)
        return listOf(LinkEvent.Withdrawn(id))
    }

    override fun answer(
        id: String,
        allow: Boolean,
        always: Boolean,
        instead: String?,
    ): Boolean {
        val (rpcId, options) = asked.remove(id) ?: return false
        val pick = options.objects().ofKind(if (allow) listOf("allow_once", "allow_always") else listOf("reject_once", "reject_always"))
        reply(rpcId, pick?.let { selected(it.optString("optionId")) } ?: CANCELLED)
        return false
    }

    private fun List<JSONObject>.ofKind(kinds: List<String>) = kinds.firstNotNullOfOrNull { k -> firstOrNull { it.optString("kind") == k } }

    private fun selected(optionId: String) = json("outcome" to json("outcome" to "selected", "optionId" to optionId))

    override fun handle(
        method: String,
        id: Any?,
        params: JSONObject,
    ): List<LinkEvent>? =
        when (method) {
            "session/update" -> if (loading) emptyList() else update(params.optJSONObject("update") ?: JSONObject())
            "session/request_permission" -> if (id == null) emptyList() else permission(id, params)
            "elicitation/create" -> if (id == null) emptyList() else question(id, params)
            "\$/cancel_request" -> withdraw("p${params.opt("requestId")}") + withdraw("q${params.opt("requestId")}")
            "_x.ai/session_notification" -> grokTurnEnded(params.optJSONObject("update") ?: JSONObject())
            // fs/… or terminal/…, which we said we don't offer; notifications (_x.ai/…) need nothing.
            else -> null
        }

    private fun update(u: JSONObject): List<LinkEvent> {
        val kind = u.optString("sessionUpdate")
        val id = u.optString("toolCallId")
        if (id.isNotEmpty() && kind in setOf("tool_call", "tool_call_update")) toolCalls[id] = known(u)
        return when (kind) {
            "agent_message_chunk" ->
                u.optJSONObject("content")?.takeIf { it.optString("type") == "text" }?.optString("text")
                    // Copilot's note of the file a change it was allowed touched, sent as reply text: not to be read out.
                    ?.takeUnless { NOTICE.matches(it) }
                    ?.let { listOf(LinkEvent.Text(it)) } ?: emptyList()
            "tool_call" -> listOf(LinkEvent.Working, LinkEvent.Step(Steps.acpLabel(u), Steps.acpPaths(u).filter(::isImage).map { if (it.startsWith('/')) it else "$cwd/$it" }))
            "agent_thought_chunk" -> listOf(LinkEvent.Thinking)
            else -> emptyList()
        }
    }

    private fun known(call: JSONObject): JSONObject {
        val all = JSONObject()
        for (from in listOfNotNull(toolCalls[call.optString("toolCallId")], call)) {
            for (k in from.keys()) if (!from.isNull(k) && from.get(k) != "") all.put(k, from.get(k))
        }
        return all
    }

    private fun permission(
        rpcId: Any,
        params: JSONObject,
    ): List<LinkEvent> {
        val options = params.optJSONArray("options") ?: JSONArray()
        if (stopping) {
            reply(rpcId, CANCELLED)
            return emptyList()
        }
        val call = known(params.optJSONObject("toolCall") ?: JSONObject())
        val id = "p$rpcId"
        if (options.objects().count { it.optString("kind") == "allow_once" } > 1) return choice(id, rpcId, call, options.objects())
        asked[id] = rpcId to options
        return listOf(LinkEvent.Ask(id, Steps.acpLabel(call), Steps.acpDetail(call), Steps.acpAlwaysKey(call)))
    }

    /** Cursor and Command Code ask a question as a permission request whose options are the answers. */
    private fun choice(
        id: String,
        rpcId: Any,
        call: JSONObject,
        options: List<JSONObject>,
    ): List<LinkEvent> {
        val text = QuestionForm.text(call.optString("title"), Steps.acpDetail(call), Steps.acpText(call))
        return ask(
            id,
            QuestionForm(QuestionForm.options(text, options)) { result ->
                val option =
                    when (result) {
                        is QuestionForm.Result.Answered -> result.content.optString("option")
                        QuestionForm.Result.Declined -> options.ofKind(listOf("reject_once", "reject_always"))?.optString("optionId")
                        QuestionForm.Result.Withdrawn -> null
                    }
                reply(rpcId, option?.let(::selected) ?: CANCELLED)
            },
        )
    }

    private fun question(
        rpcId: Any,
        params: JSONObject,
    ): List<LinkEvent> {
        val steps = if (stopping) null else QuestionForm.acpSteps(params)
        if (steps == null) {
            reply(rpcId, json("action" to if (stopping) "cancel" else "decline"))
            return emptyList()
        }
        return ask(
            "q$rpcId",
            QuestionForm(steps) { result ->
                reply(
                    rpcId,
                    when (result) {
                        is QuestionForm.Result.Answered -> json("action" to "accept", "content" to result.content)
                        QuestionForm.Result.Declined -> json("action" to "decline")
                        QuestionForm.Result.Withdrawn -> json("action" to "cancel")
                    },
                )
            },
        )
    }

    companion object {
        private val CANCELLED get() = json("outcome" to json("outcome" to "cancelled"))

        /** A chunk that's a whole "Info: /path" line, Copilot's after an approved file change. */
        private val NOTICE = Regex("Info: /\\S+\\s*")

        /** omp's "Internal error" has the details in its data ("No model selected.\n\nUse /login, …"). */
        fun reason(error: JSONObject) =
            error.optJSONObject("data")?.optString("details")?.trim()?.takeIf { it.isNotEmpty() }?.replace(Regex("\\s*\\n\\s*"), " ")
                ?: error.optString("message")
    }
}
