package dev.omalauncher.voice

enum class Orb(
    val key: String,
    val word: String,
    val default: Boolean,
) {
    Here("talkHere", "here", false),
    Screen("orbScreen", "screen", true),
    Caption("orbCaption", "caption", true),
    FollowUp("orbFollowUp", "followUp", true),
    Brief("orbShortReplies", "brief", false),
    Flash("orbFlash", "flash", true),
    DoubleStop("orbDoubleStop", "doubleStop", true),
    WakeWord("wakeWord", "wakeWord", false),
    Fast("orbFast", "fast", false),
    Awake("orbAwake", "awake", true),
    Wait("orbWait", "wait", true),
    Notes("orbNotes", "notes", true),
    KeepGoing("orbKeepGoing", "keepGoing", false),
    Shake("orbShake", "shake", true),
}
