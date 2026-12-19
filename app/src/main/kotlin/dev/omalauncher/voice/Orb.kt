package dev.omalauncher.voice

enum class Orb(
    val key: String,
    val default: Boolean,
) {
    Here("talkHere", false),
    Screen("orbScreen", true),
    Caption("orbCaption", true),
    FollowUp("orbFollowUp", true),
    Brief("orbBrief", true),
    Flash("orbFlash", true),
    DoubleStop("orbDoubleStop", true),
    WakeWord("wakeWord", false),
}
