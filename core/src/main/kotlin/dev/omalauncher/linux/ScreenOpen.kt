package dev.omalauncher.linux

class OpenableApp(
    val id: String,
    val name: String,
    val linux: LinuxApp? = null,
)

internal fun appsCalled(
    target: String,
    apps: Collection<OpenableApp>,
): List<OpenableApp> {
    val (linux, android) = apps.partition { it.linux != null }
    val exact = listOf<(OpenableApp) -> Boolean>({ it.id.equals(target, true) }, { it.name.equals(target, true) })
    val partly = listOf<(OpenableApp) -> Boolean>({ it.name.contains(target, true) })
    for (matches in listOf(exact, partly)) {
        for (kind in listOf(android, linux)) {
            for (match in matches) kind.filter(match).distinctBy { it.id }.takeIf { it.isNotEmpty() }?.let { return it }
        }
    }
    return emptyList()
}

internal fun settingsPage(target: String): String? =
    target.takeIf { it.startsWith("settings:", ignoreCase = true) }?.substringAfter(':')?.trim('/', ' ')?.lowercase()?.replace(Regex("[ _-]"), "")?.let { SETTINGS_PAGES[it] ?: "android.settings.SETTINGS" }

private val SETTINGS_PAGES =
    mapOf(
        "wifi" to "android.settings.WIFI_SETTINGS",
        "bluetooth" to "android.settings.BLUETOOTH_SETTINGS",
        "network" to "android.settings.WIRELESS_SETTINGS",
        "data" to "android.settings.DATA_USAGE_SETTINGS",
        "airplane" to "android.settings.AIRPLANE_MODE_SETTINGS",
        "nfc" to "android.settings.NFC_SETTINGS",
        "vpn" to "android.settings.VPN_SETTINGS",
        "display" to "android.settings.DISPLAY_SETTINGS",
        "sound" to "android.settings.SOUND_SETTINGS",
        "battery" to "android.intent.action.POWER_USAGE_SUMMARY",
        "storage" to "android.settings.INTERNAL_STORAGE_SETTINGS",
        "apps" to "android.settings.MANAGE_APPLICATIONS_SETTINGS",
        "location" to "android.settings.LOCATION_SOURCE_SETTINGS",
        "security" to "android.settings.SECURITY_SETTINGS",
        "accessibility" to "android.settings.ACCESSIBILITY_SETTINGS",
        "keyboard" to "android.settings.INPUT_METHOD_SETTINGS",
        "language" to "android.settings.LOCALE_SETTINGS",
        "date" to "android.settings.DATE_SETTINGS",
        "about" to "android.settings.DEVICE_INFO_SETTINGS",
    )
