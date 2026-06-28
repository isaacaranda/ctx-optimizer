# Metrics, Gain, and Status Line Design

## Goal

Measure actual context reduction for Claude Code Bash tool output, retain aggregateable local metrics for 15 days, expose reports through `gain`, and optionally display current-session savings in Claude Code's status line without destroying an existing customization.

## Scope

This increment adds SQLite metrics, gain reports, status-line rendering and installation lifecycle support. It does not add raw-output recovery, optimization levels, new command optimizers, or additional AI-agent integrations.

## Metrics Data

Each successful `PostToolUse` Bash optimization records one event after the final `updatedToolOutput` text has been rendered. Measurements use UTF-8 bytes and actual line counts from the original `stdout + stderr` and the exact replacement output sent to Claude.

No command text, working-directory path, source code, raw output, prompt, username, hostname, token, secret, or error body is stored.

Database location:

- Windows: `%LOCALAPPDATA%/ctx-optimizer/metrics.db`
- Linux: `${XDG_DATA_HOME:-~/.local/share}/ctx-optimizer/metrics.db`
- macOS: `~/Library/Application Support/ctx-optimizer/metrics.db`

Schema:

```sql
CREATE TABLE IF NOT EXISTS optimization_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    occurred_at TEXT NOT NULL,
    session_id TEXT NOT NULL,
    optimizer TEXT NOT NULL,
    original_bytes INTEGER NOT NULL CHECK (original_bytes >= 0),
    optimized_bytes INTEGER NOT NULL CHECK (optimized_bytes >= 0),
    original_lines INTEGER NOT NULL CHECK (original_lines >= 0),
    optimized_lines INTEGER NOT NULL CHECK (optimized_lines >= 0)
);

CREATE INDEX IF NOT EXISTS idx_events_occurred_at
ON optimization_events(occurred_at);

CREATE INDEX IF NOT EXISTS idx_events_session
ON optimization_events(session_id, occurred_at);
```

SQLite connections enable WAL mode, foreign keys, and a 5-second busy timeout. Inserts use short transactions. Metrics failures are written only to hook stderr and never prevent or modify the Claude hook response.

## Retention

Events older than 15 days are deleted at most once per local calendar day. The cleanup boundary is `occurred_at < now - 15 days`. A small metadata table stores the last cleanup date so every hook does not issue a delete.

## Gain Reports

Commands:

```text
ctx gain
ctx gain --session
ctx gain --daily
ctx gain --history
ctx gain --json
```

`gain` summarizes the retained 15-day window. `--session` reads a required `--session-id` when called manually; the status-line integration supplies the current `session_id` automatically. `--daily` groups by local date. `--history` returns the most recent optimization events without exposing command content. `--json` changes any report to stable machine-readable JSON.

Every aggregate reports command count, original bytes, optimized bytes, saved bytes clamped to zero, and savings percentage. Outputs larger than inputs remain visible but never produce negative saved-byte totals.

## Status Line

The managed command is:

```text
java -jar <installed-jar> statusline
```

Claude Code sends session JSON on stdin. The command extracts `session_id`, queries current-session metrics, and prints:

```text
CTX | 14 cmds | 184 KB -> 42 KB | ahorro 77%
```

Before the first optimized command it prints `CTX | sin comandos optimizados`.

Claude Code supports one `statusLine` configuration. If none exists, ctx-optimizer can install its command directly. If one exists and composition is approved, ctx-optimizer stores the complete original `statusLine` JSON in `statusline-backup.json`, installs its own command, executes the original command with the same stdin JSON, prints the original output unchanged, then prints CTX metrics as a separate line.

The delegate runs in the inherited working directory and through the platform shell used by Claude hooks. Delegate failure is ignored after a concise diagnostic; CTX metrics still render. Recursion is prevented by rejecting a delegate that already points to ctx-optimizer.

## Installation UX

Interactive default:

```text
¿Deseas mostrar metricas de ctx-optimizer en la barra inferior? [s/N]
```

When an existing status line is found:

```text
Ya existe una statusLine configurada.
¿Deseas conservarla y agregar CTX como segunda linea? [s/N]
```

Flags:

- `--statusline`: install or compose without prompting.
- `--no-statusline`: do not install or alter status line.
- Supplying both is a CLI error.

When neither flag is supplied and stdin is not interactive, installation preserves any existing status line and skips adding a new one. The hooks are still installed.

Reinstallation updates the managed JAR, hooks, and managed status-line command without duplicating them. It never overwrites the stored original delegate with the already-managed ctx-optimizer status line.

## Uninstallation

Uninstallation removes managed hooks and the managed JAR as before. If ctx-optimizer owns `statusLine`, it restores the complete original object from `statusline-backup.json`; if no original existed, it removes the managed field. It then removes its status-line backup. A status line changed manually after installation is not overwritten during uninstall.

The metrics database is retained by default so uninstall/reinstall does not erase analytics. A future explicit purge command is outside this increment.

## Packaging

Use Xerial `sqlite-jdbc` with the default cross-platform native bundle. Maven Shade must append `META-INF/services/java.sql.Driver` so JDBC discovery works from the universal JAR. The resulting artifact remains `target/ctx-optimizer.jar` and requires Java 21.

## Testing

Tests use temporary directories and databases. Coverage includes schema initialization, exact byte measurement, concurrent inserts, 15-day retention, all report modes, stable JSON, status-line rendering, empty sessions, installation prompts, both non-interactive flags, preservation/composition/restoration of existing status lines, idempotent reinstall, delegate failure, metrics failure that leaves hook output intact, shaded-JAR JDBC loading, and a packaged-JAR smoke test.
