package dev.omalauncher.apps

internal fun <T> drawerOrder(
    apps: List<T>,
    sort: String,
    used: (T) -> Long?,
    since: (T) -> Long,
): List<T> =
    when (sort) {
        "used" -> apps.sortedByDescending { used(it) ?: Long.MIN_VALUE }
        "new" -> apps.sortedByDescending(since)
        else -> apps
    }
