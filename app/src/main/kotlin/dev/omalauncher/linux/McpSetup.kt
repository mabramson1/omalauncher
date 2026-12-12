package dev.omalauncher.linux

object McpSetup {
    private const val PATHS = "export PATH=\"\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH\""
    private const val CODEX = "\$HOME/.codex/config.toml"

    fun command(on: Boolean): String =
        if (on) {
            "$PATHS; " +
                "if command -v claude >/dev/null 2>&1; then claude mcp get phone >/dev/null 2>&1 || claude mcp add --scope user phone -- omalauncher mcp; fi; " +
                "if command -v codex >/dev/null 2>&1; then mkdir -p \"\$HOME/.codex\"; grep -qx '\\[mcp_servers.phone\\]' \"$CODEX\" 2>/dev/null || " +
                "printf '\\n[mcp_servers.phone]\\ncommand = \"omalauncher\"\\nargs = [\"mcp\"]\\n' >>\"$CODEX\"; fi; true"
        } else {
            "$PATHS; " +
                "if command -v claude >/dev/null 2>&1; then claude mcp remove --scope user phone >/dev/null 2>&1; fi; " +
                "if [ -f \"$CODEX\" ]; then sed -i '/^\\[mcp_servers.phone\\]\$/,/^args = \\[\"mcp\"\\]\$/d' \"$CODEX\"; fi; true"
        }
}
