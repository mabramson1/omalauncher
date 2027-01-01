package dev.omalauncher.voice

internal object Patience {
    private const val UNFINISHED_MS = 2_000L
    private const val LONG_MS = 500L
    private const val LONG_WORDS = 12

    private val OPEN =
        Regex(
            "(?:^|[\\s,])(?:and|or|but|so|then|because|cause|if|when|while|with|without|about|for|from|to|at|by|of|into|onto|than|as|like|the|an?|my|your|his|her|their|our|this is|is|are|was|were|will|would|can|could|should|" +
                "that i|i|i'm|i'll|it's|um+|uh+|er+|hmm+)$|,$|…$|\\.\\.\\.$",
            RegexOption.IGNORE_CASE,
        )
    private val WHOLE = Regex("\\b(?:what|who|where|which|how|that)\\b.*\\b(?:about|for|from|to|at|by|of|like|is|are|was|were|with)$|\\b(?:look|sounds?|feels?) like$|\\bi am$", RegexOption.IGNORE_CASE)

    fun unfinished(said: String): Boolean {
        val end = said.trim().trimEnd('.', ' ')
        if (said.trim().endsWith('?')) return false
        return OPEN.containsMatchIn(if (said.trim().endsWith("...")) said.trim() else end) && !WHOLE.containsMatchIn(end)
    }

    fun rest(
        said: String,
        usual: Long,
    ): Long =
        when {
            unfinished(said) -> usual + UNFINISHED_MS
            said.trim().split(' ').size >= LONG_WORDS -> usual + LONG_MS
            else -> usual
        }
}

internal class Turn(
    private val quiet: Long?,
    private val wait: Long?,
) {
    private var since = 0L
    private var said = ""
    private var speaking = false
    private var tellsVoice = false
    private var caughtUp = 0L

    fun began(at: Long) {
        since = at
        said = ""
        speaking = false
        tellsVoice = false
        caughtUp = 0
    }

    fun voice(
        on: Boolean,
        at: Long,
        toldAt: Long = at,
    ) {
        tellsVoice = true
        speaking = on
        since = at
        caughtUp = toldAt + CATCHES_UP_MS
    }

    fun text(
        text: String,
        at: Long,
    ) {
        said = text
        if (!tellsVoice) since = at
    }

    fun endsAt(): Long? =
        when {
            speaking -> null
            said.isBlank() -> wait?.let { maxOf(since + it, caughtUp) }
            else -> quiet?.let { maxOf(since + Patience.rest(said, it), caughtUp) }
        }

    private companion object {
        const val CATCHES_UP_MS = 400L
    }
}
