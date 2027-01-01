package dev.omalauncher.ui.settings

import dev.omalauncher.SettingsPage

internal class SettingsHit(
    val page: SettingsPage?,
    val title: String,
    val about: String,
    val within: String? = null,
    val row: Boolean = true,
)

internal fun searchSettings(
    all: List<SettingsHit>,
    query: String,
): List<SettingsHit> {
    val words = query.lowercase().split(' ').filter(String::isNotEmpty)
    if (words.isEmpty()) return emptyList()

    fun SettingsHit.inTitle() = words.count { it in title.lowercase() }
    return all.filter { hit -> words.all { it in hit.title.lowercase() || it in hit.about.lowercase() } }.sortedByDescending { it.inTitle() }
}
