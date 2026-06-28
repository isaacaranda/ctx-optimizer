# Universal JAR Installer Design

## Goal

Distribute one Java 21 JAR that can install the Claude Code integration globally on Windows, Linux, and macOS without requiring users to edit JSON or preserve the downloaded JAR location.

## Design

`install claude --global` locates the running JAR, copies it to an OS-specific application data directory as `ctx-optimizer.jar`, backs up `~/.claude/settings.json`, and merges the `PreToolUse` and `PostToolUse` Bash handlers without removing unrelated settings. Re-running installation replaces the managed JAR and managed hook handlers without creating duplicates.

`uninstall claude --global` removes only handlers managed by ctx-optimizer and deletes the installed JAR. `doctor` checks Java 21, the installed artifact, settings validity, and both hook registrations.

Application data locations are `%LOCALAPPDATA%/ctx-optimizer` on Windows, `~/Library/Application Support/ctx-optimizer` on macOS, and `${XDG_DATA_HOME:-~/.local/share}/ctx-optimizer` on Linux. Claude settings remain at `~/.claude/settings.json` on all platforms.

## Safety

Settings writes use a sibling temporary file followed by an atomic move when supported. Existing settings receive a `.bak` backup before mutation. Tests use temporary directories and injected environment values; they never modify the real user profile.
