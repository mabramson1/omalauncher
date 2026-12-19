package dev.omalauncher.linux

fun screenPrompt(
    app: String,
    screen: String,
    picture: Boolean,
): String {
    val shown = if (screen.length > MAX_SCREEN) screen.take(MAX_SCREEN) + "\n…" else screen
    return "I'm looking at $app on my phone. This is its screen as `omalauncher screen` reads it:\n$shown\n" +
        (if (picture) "The picture attached is a screenshot of it. " else "") +
        "Answer what I ask about it. To act on it, use omalauncher screen; the ids above are from this reading, so list the screen again before tapping by id."
}

private const val MAX_SCREEN = 8000
