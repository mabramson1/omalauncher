package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value

object McpSetup {
    private const val PATHS = "export PATH=\"\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH\""
    private const val CODEX = "\$HOME/.codex/config.toml"
    private const val GROK = "\$HOME/.grok/config.toml"
    private const val ANTIGRAVITY = "\$HOME/.gemini/config/mcp_config.json"
    const val CURSOR = ".cursor/mcp.json"
    private const val NAME = "phone"

    fun command(on: Boolean): String =
        if (on) {
            "$PATHS; " +
                "if command -v claude >/dev/null 2>&1; then claude mcp get phone >/dev/null 2>&1 || claude mcp add --scope user phone -- omalauncher mcp; fi; " +
                "if command -v codex >/dev/null 2>&1; then mkdir -p \"\$HOME/.codex\"; grep -qx '\\[mcp_servers.phone\\]' \"$CODEX\" 2>/dev/null || " +
                "printf '\\n[mcp_servers.phone]\\ncommand = \"omalauncher\"\\nargs = [\"mcp\"]\\n' >>\"$CODEX\"; fi; " +
                "if command -v grok >/dev/null 2>&1; then grep -qx '\\[mcp_servers.phone\\]' \"$GROK\" 2>/dev/null || grok mcp add phone -- omalauncher mcp >/dev/null 2>&1; fi; " +
                "if command -v agy >/dev/null 2>&1; then grep -q '\"phone\"' \"$ANTIGRAVITY\" 2>/dev/null || agy mcp add phone omalauncher mcp >/dev/null 2>&1; fi; true"
        } else {
            "$PATHS; " +
                "if command -v claude >/dev/null 2>&1; then claude mcp remove --scope user phone >/dev/null 2>&1; fi; " +
                "if [ -f \"$CODEX\" ]; then sed -i '/^\\[mcp_servers.phone\\]\$/,/^args = \\[\"mcp\"\\]\$/d' \"$CODEX\"; fi; " +
                "if command -v grok >/dev/null 2>&1; then grok mcp remove phone >/dev/null 2>&1; fi; " +
                "if command -v agy >/dev/null 2>&1; then agy mcp remove phone >/dev/null 2>&1; fi; true"
        }

    fun mcpServersJson(
        existing: String?,
        on: Boolean,
    ): String? {
        val root = existing?.takeIf { it.isNotBlank() }?.let { runCatching { Json.parse(it) as? Obj }.getOrNull() ?: return null } ?: Obj(emptyMap())
        val servers = (root.fields["mcpServers"] as? Obj)?.fields.orEmpty()
        val entry = Obj(mapOf("command" to Str("omalauncher"), "args" to Lst(listOf(Str("mcp")))))
        val wanted: Map<String, Value> = if (on) servers + (NAME to entry) else servers - NAME
        if (wanted == servers && existing != null) return null
        if (!on && existing == null) return null
        return Json.write(Obj(root.fields + ("mcpServers" to Obj(wanted))))
    }
}
