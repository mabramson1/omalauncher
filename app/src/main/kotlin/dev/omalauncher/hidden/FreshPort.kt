package dev.omalauncher.hidden

import java.net.ConnectException

internal suspend fun <P : Any, T> throughFreshPort(
    next: suspend (refused: P?) -> P?,
    startAgain: suspend () -> Boolean,
    use: suspend (P) -> T,
): T? {
    var refused: P? = null
    var shut: ConnectException? = null
    var startedAgain = false
    while (true) {
        val port = next(refused)
        if (port == null) {
            if (!startedAgain && startAgain()) {
                startedAgain = true
                continue
            }
            shut?.let { throw it }
            return null
        }
        try {
            return use(port)
        } catch (e: ConnectException) {
            shut = e
            refused = port
        }
    }
}
