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
    Warm("orbWarm", "warm", true),
    CheckIn("orbCheckIn", "checkIn", true),
    AutoModel("orbAutoModel", "autoModel", false),
    History("orbHistory", "history", true),
    Undo("orbUndo", "undo", true),
    AutoNotes("orbAutoNotes", "autoNotes", true),
    Game("orbGame", "game", true),
    Solver("orbSolver", "solver", true),
    LiveReply("orbLiveReply", "liveReply", true),
    Video("orbVideo", "video", true),
    Watch("orbWatch", "watch", false),
    Share("orbShare", "share", true),
    FastPath("orbFastPath", "fastPath", true),
    Quick("orbQuick", "quick", true),
    Learn("orbLearn", "learn", true),
    Handoff("orbHandoff", "handoff", true),
    Conversation("orbConversation", "conversation", true),
    BargeIn("orbBargeIn", "bargeIn", true),
    Skydive("orbSkydive", "skydive", true),
    LowEnergy("orbLowEnergy", "lowEnergy", false),
    TypingMic("orbTypingMic", "typingMic", false),
    ;

    companion object {
        val RUNS_UNASKED = setOf(WakeWord, FollowUp, Conversation, BargeIn, Warm, Watch)

        fun does(
            o: Orb,
            on: (Orb) -> Boolean,
        ): Boolean = on(o) && !(o in RUNS_UNASKED && on(LowEnergy))
    }
}
