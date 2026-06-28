# Claude Code Hooks Integration Design

## Goal

Integrate `ctx-optimizer` with Claude Code hooks so Bash commands are checked before execution and successful Bash output is reduced before Claude receives it.

## Architecture

The executable JAR exposes `claude-hook pre` and `claude-hook post`. Both commands read Claude Code hook JSON from standard input and write only valid hook JSON to standard output.

- `pre` reads `tool_input.command`, evaluates it with the existing `CommandPolicy`, and returns `deny` for blocked commands, `ask` for commands requiring confirmation, or no decision for allowed commands.
- `post` reads the Bash `tool_response`, passes `stdout` and `stderr` through the existing optimizer engine, and returns a schema-compatible `updatedToolOutput`.
- The integration applies only to the Claude Code `Bash` tool. Failed tool calls remain unchanged so Claude keeps the original diagnostic.

## Error Handling

Malformed hook input exits non-zero and reports a concise error on stderr. Hook stdout remains free of logs because Claude interprets it as protocol output.

## Testing

Unit tests cover allow, ask, deny, output replacement, redaction, and malformed input. CLI tests verify stdin/stdout behavior, followed by a packaged-JAR smoke test.
