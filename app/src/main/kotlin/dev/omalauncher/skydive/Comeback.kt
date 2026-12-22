package dev.omalauncher.skydive

import dev.omalauncher.voice.LiveProtocol

internal class Comeback {
    var token = true
        private set

    var plainSpeech = false
        private set

    var plainSetup = false
        private set

    var model = LiveProtocol.MODEL
        private set

    var connected = false
        private set

    var handle: String? = null

    private var leaving = false
    private var retries = 0

    fun ready() {
        connected = true
    }

    fun works() {
        retries = 0
    }

    fun leaving() {
        leaving = true
    }

    fun withoutToken() {
        token = false
    }

    fun after(reason: String): Long? {
        val refused = REFUSED.containsMatchIn(reason)
        if (connected) {
            if (leaving && handle != null) {
                leaving = false
                return 0
            }
            if (handle != null && SESSION_PROBLEM.containsMatchIn(reason)) {
                handle = null
                return 0
            }
            if (refused || retries >= WAITS.size) return null
            if (retries == WAITS.lastIndex) handle = null
            return WAITS[retries++]
        }
        when {
            token -> token = false
            !plainSpeech && SPEECH_PROBLEM.containsMatchIn(reason) -> plainSpeech = true
            !plainSetup && SETUP_PROBLEM.containsMatchIn(reason) -> plainSetup = true
            model == LiveProtocol.MODEL && MODEL_PROBLEM.containsMatchIn(reason) -> model = LiveProtocol.FALLBACK_MODEL
            refused || retries >= FIRST_TRIES -> return null
            else -> {
                retries++
                return FIRST_WAIT_MS
            }
        }
        return 0
    }

    private companion object {
        val WAITS = listOf(200L, 1_000L, 2_500L)
        const val FIRST_TRIES = 2
        const val FIRST_WAIT_MS = 700L
        val SESSION_PROBLEM = Regex("session|handle|resum|expired", RegexOption.IGNORE_CASE)
        val SETUP_PROBLEM = Regex("behavior|compression|sliding|trigger_?tokens|target_?tokens|realtime_?input|activity_?detection|silence|unknown name|invalid json|schema", RegexOption.IGNORE_CASE)
        val SPEECH_PROBLEM = Regex("voice|language|speech", RegexOption.IGNORE_CASE)
        val REFUSED = Regex("api key|quota|exhausted|billing|permission|invalid", RegexOption.IGNORE_CASE)
        val MODEL_PROBLEM = Regex("model|not found|not supported|permission|unavailable", RegexOption.IGNORE_CASE)
    }
}
