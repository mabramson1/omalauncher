package dev.omalauncher.widgets.runtime

import java.util.concurrent.ConcurrentHashMap

internal class NotificationPictures<T : Any> {
    data class Shown<T>(
        val name: String,
        val posted: Long,
        val load: () -> T?,
    )

    private data class Known(
        val posted: Long,
        val src: String?,
    )

    private val pictures = ConcurrentHashMap<String, T>()

    private var known = emptyMap<String, Known>()

    private var serial = 0

    operator fun get(src: String): T? = pictures[src]

    @Synchronized
    fun sources(shown: List<Shown<T>>): Map<String, String?> {
        known = shown.associate { s -> s.name to (known[s.name]?.takeIf { it.posted == s.posted } ?: Known(s.posted, s.load()?.let(::keep))) }
        pictures.keys.retainAll(known.values.mapNotNullTo(HashSet()) { it.src })
        return known.mapValues { it.value.src }
    }

    private fun keep(picture: T): String {
        val src = "$PREFIX${++serial}"
        pictures[src] = picture
        return src
    }

    companion object {
        const val PREFIX = "notification:"
    }
}
