package dev.omalauncher.linux

object AgentHeadless {
    private const val READ_TOOLS = "mcp__phone__phone_notifications,mcp__phone__phone_calendar,mcp__phone__phone_read,mcp__phone__phone_notify"

    fun command(
        bin: String,
        prompt: String,
        continuing: Boolean,
    ): String? {
        val q = shellQuote(if (prompt.startsWith("-")) " $prompt" else prompt)
        return when (bin) {
            "claude" -> "claude -p ${if (continuing) "--continue " else ""}--allowedTools $READ_TOOLS $q"
            "codex" -> if (continuing) "codex exec resume --last $q" else "codex exec $q"
            "gemini" -> "gemini -p $q"
            "opencode" -> "opencode run ${if (continuing) "--continue " else ""}$q"
            "qwen" -> "qwen -p $q"
            else -> null
        }
    }
}
