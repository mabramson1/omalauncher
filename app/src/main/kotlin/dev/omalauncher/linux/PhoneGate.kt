package dev.omalauncher.linux

object PhoneGate {
    val SOURCES =
        listOf(
            "notifications", "calendar", "calls", "sms", "media", "battery", "power", "device", "system", "network", "volume", "alarm", "modes",
            "sim", "airpods", "location", "motion", "apps", "agents", "recent", "drawer",
        )

    enum class Gate { Free, Ask }

    private val FREE = setOf("media", "volume", "torch", "haptic", "notify", "copy", "url", "app", "androidApp", "open", "settings", "launcher", "dnd", "share", "location", "airpods", "calendar")

    fun gate(
        name: String,
        first: String?,
    ): Gate? =
        when (name) {
            in FREE -> Gate.Free
            "notification" -> if (first in setOf("action", "reply", "clear")) Gate.Ask else if (first in setOf("open", "dismiss", "snooze")) Gate.Free else null
            "calls" -> if (first in setOf("call", "delete")) Gate.Ask else if (first in setOf("open", "contact", "request", "undo")) Gate.Free else null
            "sms" -> if (first == "send") Gate.Ask else if (first in setOf("open", "request")) Gate.Free else null
            else -> null
        }
}
