package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenView

internal sealed interface Instant {
    data object Stop : Instant

    data class Go(
        val place: String,
    ) : Instant

    data class Scroll(
        val way: String,
    ) : Instant

    data class Open(
        val name: String,
    ) : Instant

    data class Tap(
        val label: String,
    ) : Instant

    companion object {
        fun read(said: String): Instant? {
            val text = plain(said)
            return when {
                text.isEmpty() -> null
                STOP.matches(text) -> Stop
                BACK.matches(text) -> Go("back")
                HOME.matches(text) -> Go("home")
                RECENTS.matches(text) -> Go("recents")
                NOTIFICATIONS.matches(text) -> Go("notifications")
                else ->
                    SCROLL.matchEntire(text)?.let { m -> Scroll(if (m.groupValues[1] == "swipe") OPPOSITE.getValue(m.groupValues[2]) else m.groupValues[2]) }
                        ?: OPEN.matchEntire(text)?.let { Open(it.groupValues[1]) }
                        ?: TAP.matchEntire(text)?.let { Tap(it.groupValues[1]) }
            }
        }

        fun app(
            name: String,
            labels: List<String>,
        ): String? = labels.filter { plain(it) == plain(name) }.distinct().singleOrNull()

        fun target(
            label: String,
            view: ScreenView,
        ): Int? {
            val want = plain(label)
            val hits = view.nodes.withIndex().filter { (_, n) -> n.click && !n.disabled && n.said.any { plain(it) == want } }
            return hits.singleOrNull()?.let { view.ids[it.index] }
        }

        fun same(
            a: String,
            b: String,
        ): Boolean = plain(a) == plain(b)

        fun plain(text: String): String {
            var t = text.lowercase().replace(PUNCTUATION, " ").replace(SPACE, " ").trim()
            while (true) {
                val next = t.replace(BEFORE, "").replace(AFTER, "").trim()
                if (next == t) return t
                t = next
            }
        }

        private val PUNCTUATION = Regex("[^\\p{L}\\p{N}+&' ]")
        private val SPACE = Regex("\\s+")
        private val BEFORE = Regex("^(hey|ok|okay|please|can you|could you|would you|now|just|and|then|so|um|uh|alright|great|good|yes|yeah)\\s+")
        private val AFTER = Regex("\\s+(please|now|for me|thanks|thank you|again)$")
        private val STOP = Regex("(stop|stop it|stop that|stop now|wait|wait wait|hold on|cancel|cancel that|never mind|nevermind|halt|freeze|(stop|turn off) (the )?autopilot|autopilot off)")
        private val BACK = Regex("(go )?back|go back a (screen|page)")
        private val HOME = Regex("(go )?home|(go to )?(the |my )?home screen")
        private val RECENTS = Regex("((show|open) )?(the |my )?(recents|recent apps|app switcher)")
        private val NOTIFICATIONS = Regex("((show|open|pull down|check) )(the |my )?(notifications|notification shade)")
        private val SCROLL = Regex("(scroll|page|swipe) (up|down|left|right)( a (bit|little|page)| more| further)?")
        private val OPEN = Regex("(?:open|launch|start|go to|switch to|bring up)(?: up)?(?: the| my)? (.+?)(?: app)?")
        private val TAP = Regex("(?:tap|click|press|hit|select|choose)(?: on)?(?: the)? (.+?)(?: button| icon| tab| link)?")
        private val OPPOSITE = mapOf("up" to "down", "down" to "up", "left" to "right", "right" to "left")
    }
}
