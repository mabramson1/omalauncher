package dev.omalauncher.linux

object AgentHeadless {
    private const val ALLOWED_TOOLS = "mcp__phone__phone_notifications,mcp__phone__phone_calendar,mcp__phone__phone_texts,mcp__phone__phone_calls,mcp__phone__phone_read,mcp__phone__phone_notify,mcp__phone__phone_screen,mcp__phone__phone_screen_act,mcp__phone__phone_task"

    fun thought(
        bin: String,
        prompt: String,
    ): String? = if (bin == "claude") "claude -p --allowedTools WebSearch,WebFetch ${shellQuote(prompt)}" else command(bin, prompt, continuing = false)

    fun command(
        bin: String,
        prompt: String,
        continuing: Boolean,
    ): String? {
        val q = shellQuote(if (prompt.startsWith("-")) " $prompt" else prompt)
        return when (bin) {
            "claude" -> "claude -p ${if (continuing) "--continue " else ""}--allowedTools $ALLOWED_TOOLS $q"
            "codex" -> if (continuing) "codex exec resume --last $q" else "codex exec $q"
            "gemini" -> "gemini -p $q"
            "opencode" -> "opencode run ${if (continuing) "--continue " else ""}$q"
            "qwen" -> "qwen -p $q"
            "grok" -> "grok --no-auto-update -p $q"
            "cursor-agent" -> "cursor-agent -p --output-format text $q"
            "agy" -> "script -qec ${shellQuote("agy -p $q")} /dev/null | tr -d '\\r'"
            else -> null
        }
    }
}
