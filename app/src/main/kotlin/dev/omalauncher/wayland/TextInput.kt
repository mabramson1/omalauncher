package dev.omalauncher.wayland

class TextInputManager(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "zwp_text_input_manager_v3"

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> client.server.input.addTextInput(client.register(TextInput(client, args.newId(), version)))
        }
    }
}

class TextInput(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "zwp_text_input_v3"

    private var pendingEnabled: Boolean? = null
    private var pendingCursor: IntArray? = null

    private var enabled = false

    private var commits = 0

    private var preedit: String? = null

    var cursor: IntArray? = null
        private set

    val active get() = enabled

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> {
                pendingEnabled = true
                pendingCursor = null
            }
            2 -> pendingEnabled = false
            6 -> pendingCursor = intArrayOf(args.int(), args.int(), args.int(), args.int())
            7 -> {
                commits++
                pendingEnabled?.let { enabled = it }
                // text-input-v3: enabling resets the state, the cursor rectangle with it.
                cursor =
                    when {
                        !enabled -> null
                        pendingEnabled == true -> pendingCursor
                        else -> pendingCursor ?: cursor
                    }
                pendingEnabled = null
                pendingCursor = null
                if (!enabled) preedit = null
                sendState()
            }
        }
    }

    fun preedit(text: String?) {
        val shown = text?.let(::preeditTail)
        if (shown == preedit) return
        preedit = shown
        sendState()
    }

    fun commit(text: String) {
        preedit = null
        send(commitMessage(id, text))
        sendState()
    }

    private fun sendState() {
        preedit?.let { send(preeditMessage(id, it)) }
        send(event(5).uint(commits))
    }

    fun enter(surface: Surface) = send(event(0).obj(surface.id))

    fun leave(surface: Surface) {
        send(event(1).obj(surface.id))
        cursor = null
        preedit = null
    }
}

internal fun preeditMessage(
    id: Int,
    text: String?,
) = Event(id, 2).string(text).int(-1).int(-1)

internal fun commitMessage(
    id: Int,
    text: String,
) = Event(id, 3).string(text)

private const val PREEDIT_CODE_POINTS = 256

internal fun preeditTail(
    text: String,
    codePoints: Int = PREEDIT_CODE_POINTS,
): String {
    val count = text.codePointCount(0, text.length)
    return if (count <= codePoints) text else text.substring(text.offsetByCodePoints(0, count - codePoints))
}
