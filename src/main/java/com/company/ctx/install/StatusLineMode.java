package com.company.ctx.install;

/**
 * Controls how {@link ClaudeGlobalInstaller} handles the Claude Code status-line setting
 * during installation.
 *
 * <ul>
 *   <li>{@link #PROMPT} — ask the user interactively (skipped when non-interactive).</li>
 *   <li>{@link #INSTALL} — unconditionally write the managed status-line command.</li>
 *   <li>{@link #SKIP} — leave the existing status-line configuration untouched.</li>
 * </ul>
 */
public enum StatusLineMode {
    PROMPT,
    INSTALL,
    SKIP
}
