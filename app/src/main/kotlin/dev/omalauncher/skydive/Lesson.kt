package dev.omalauncher.skydive

internal class Lesson(
    val name: String,
    private val now: () -> Long,
) {
    private val kept = ArrayList<RouteStep>()
    private var typing: String? = null
    private var typingIn: Int? = null
    private var atHome = true
    private var app: String? = null
    private var actedAt = Long.MIN_VALUE / 2
    private var keyboard = false
    private var closes = false

    var over = false
        private set

    val steps: List<RouteStep> get() = kept + listOfNotNull(typing?.let(::filled))

    val full get() = kept.size >= MOST_STEPS

    fun inFront(
        pkg: String,
        label: String,
        home: Boolean,
    ) {
        if (over) return
        if (home) {
            atHome = true
            app = pkg
            settle()
            return
        }
        if (pkg == app && !atHome) return
        val led = !atHome && now() - actedAt < LED_MS
        atHome = false
        app = pkg
        if (led) return
        settle()
        if (kept.lastOrNull()?.words?.get(0) == "open") kept.removeAt(kept.lastIndex)
        kept += RouteStep(listOf("open", label))
    }

    fun did(step: RouteStep) {
        if (over) return
        settle()
        kept += step
        actedAt = now()
    }

    fun typed(
        text: String,
        secret: Boolean,
        field: Int? = null,
    ) {
        if (over) return
        if (typing != null && field != null && typingIn != null && field != typingIn) entered()
        typingIn = field
        if (secret) {
            typing = null
            over = true
            return
        }
        val before = typing
        if (text.isNotEmpty()) {
            typing = text
        } else if (before != null) {
            entered()
        }
    }

    fun keyboard(
        shown: Boolean,
        submits: Boolean = true,
    ) {
        val was = keyboard
        keyboard = shown
        if (was && !shown && !closes && submits && typing != null && !over) entered()
        closes = false
    }

    fun back() {
        if (over) return
        if (keyboard) {
            closes = true
            return
        }
        did(RouteStep(listOf("back")))
    }

    private fun entered() {
        settle()
        kept += RouteStep(listOf("key", "enter"))
        actedAt = now()
    }

    private fun settle() {
        typing?.let { kept += filled(it) }
        typing = null
    }

    private fun filled(text: String) = RouteStep(listOf("fill", text))

    companion object {
        fun secret(
            text: String,
            about: String,
        ): Boolean = SECRET.containsMatchIn(about) || (CARD.matches(text.trim()) && text.count(Char::isDigit) in CARD_DIGITS)

        const val MOST_STEPS = 60
        private const val LED_MS = 4_000L
        private val CARD_DIGITS = 13..19
        private val CARD = Regex("[\\d -]+")
        private val SECRET = Regex("passw|passcode|passphrase|(?:^|[^a-z])(?:pin|cvv|cvc|csc|ssn|otp)(?:$|[^a-z])|card.?num|security.?code|social.?security|account.?num|routing.?num", RegexOption.IGNORE_CASE)
    }
}
