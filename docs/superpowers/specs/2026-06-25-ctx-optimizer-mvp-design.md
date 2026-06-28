# ctx-optimizer MVP Design

## Goal

Build the first usable version of `ctx-optimizer`: a deterministic Java 21 CLI that reduces noisy command output for development agents while preserving critical failures, security signals, and a path to the raw output.

This MVP covers Phase 1 only:

- Safe command execution through `ctx run`.
- File and stdin optimization through `ctx file` and `ctx optimize`.
- Rule-based optimizers for Git status, Git diff, Maven output, logs, Java stacktraces, and generic text.
- Secret redaction before and after optimization.
- Standard text output and JSON output.
- Raw output access through `--raw`.
- Unit tests with focused fixtures.

Out of scope for this MVP:

- Web UI.
- Database or persistent history.
- Remote execution.
- GitHub/GitLab integrations.
- Generative AI summaries.
- Full Java/Spring parsing with JavaParser.
- Docker, Kubernetes, SQL, and repository analyzers beyond generic handling.

## Architecture

The project will be a Maven Java 21 application.

Main dependencies:

- Picocli for CLI parsing.
- Jackson for JSON output.
- JUnit 5 and AssertJ for tests.

Primary packages:

- `com.company.ctx.cli`: command classes and CLI wiring.
- `com.company.ctx.core`: optimization model, engine, detector, rendering, and limit handling.
- `com.company.ctx.security`: command policy and secret redaction.
- `com.company.ctx.optimizers`: optimizer interface and MVP optimizer implementations.
- `com.company.ctx.telemetry`: lightweight in-memory metrics.
- `com.company.ctx.config`: static default config and validation.

The CLI entrypoint is `com.company.ctx.Main`.

## Data Flow

`ctx run <command>`:

1. Parse command arguments.
2. Validate the command against the command policy.
3. Execute the command when allowed.
4. Capture stdout, stderr, exit code, and timing.
5. Redact secrets in captured output.
6. Detect input type from command and content.
7. Select the first matching optimizer.
8. Optimize content.
9. Redact the optimized result.
10. Apply output limits.
11. Render text or JSON.

`ctx file <path>`:

1. Read the file.
2. Detect input type from extension and content.
3. Optimize and render.

`ctx optimize`:

1. Read stdin.
2. Use `--type` when provided, otherwise detect from content.
3. Optimize and render.

## Core Model

`OptimizationInput` contains:

- Command and args.
- Stdout and stderr.
- Working directory.
- Input type.
- Metadata such as path, exit code, and execution duration.

`OptimizationResult` contains:

- Optimizer name.
- Status.
- Summary.
- Details.
- Raw preview.
- Findings.
- Warnings.
- Original and optimized line/byte counts.
- Reduction percentage.
- Truncation flag.

Findings use `Severity`: `INFO`, `WARNING`, `ERROR`, `CRITICAL`.

## Optimizers

### Git Status

Detects current branch, remote relation, staged/unstaged/untracked files, deletions, additions, and conflicts from normal `git status` output.

### Git Diff

For small diffs, preserves the full redacted diff. For larger diffs, reports changed files, added/removed line counts, likely Java methods, config keys, and security findings such as exposed tokens or hardcoded passwords.

### Maven

Extracts build status, modules, compilation errors, test counts, failed tests, root-cause lines, and relevant stacktrace snippets from `mvn test`, `mvn package`, and similar safe Maven commands.

### Logs

Groups messages by level and normalized text, extracts time range, counts ERROR/WARN/INFO/DEBUG/TRACE, and preserves main problems. It delegates stacktrace-heavy input to stacktrace analysis when appropriate.

### Java Stacktrace

Detects top-level and root exceptions, application frames, framework frame counts, and likely area based on package and exception terms.

### Generic

Keeps first lines, last lines, important lines, repeated-line counts, and omitted-line counts. This is the fallback for unknown content.

## Security

The command policy has three outcomes:

- `ALLOWED`: safe commands run immediately.
- `REQUIRES_CONFIRMATION`: rejected in the MVP with a clear message, because interactive confirmation is not implemented.
- `BLOCKED`: always rejected.

Allowed command families:

- `git status`, `git diff`, `git log`, `git show`
- `mvn test`, `mvn package`
- `gradle test`, `gradle build`, `./gradlew test`, `./gradlew build`
- `docker ps`, `docker logs`, `docker compose logs`
- `kubectl get`, `kubectl logs`, `kubectl describe`
- `ls`, `find`, `cat`, `rg`, `grep`

Blocked command patterns include:

- `rm`
- `dd`
- `mkfs`
- `shutdown`
- `reboot`
- `docker system prune`
- `kubectl delete`
- `drop database`
- `truncate`
- `curl | sh`
- `wget | sh`

Secret redaction covers passwords, tokens, Authorization headers, cookies, API keys, JWT-like values, GitHub tokens, AWS access keys, private key blocks, and database URLs with embedded credentials.

## Output

Text output follows:

```text
[Optimizer Name]

Status:
- SUCCESS / FAILED / PARTIAL

Summary:
- ...

Findings:
- ...

Details:
- ...

Stats:
- Original lines: X
- Optimized lines: Y
- Reduction: Z%

Raw:
- Use --raw to view full output
```

JSON output mirrors the same data with stable field names.

## Error Handling

- Unsafe commands return a failed optimization-style response and do not execute.
- Missing files return a concise CLI error.
- Unknown input falls back to the generic optimizer.
- Optimizers must not throw for malformed input; they should return partial summaries.
- Critical lines such as exceptions, failures, and security findings are preserved unless explicitly redacted.

## Testing

Unit tests will cover:

- Optimizer selection.
- Secret redaction.
- Dangerous command blocking.
- Git status parsing.
- Git diff summarization and security findings.
- Maven success and failure parsing.
- Log grouping and stacktrace detection.
- JSON rendering validity.
- Raw output behavior.

Fixtures live under `src/test/resources/fixtures`.

## Acceptance Criteria

The MVP is complete when:

1. The project builds with Maven.
2. `ctx run` can execute safe commands.
3. Dangerous commands are blocked.
4. `git status`, `git diff`, Maven, logs, stacktraces, and generic text are optimized.
5. Secrets are redacted in raw captured output and optimized output.
6. Text and JSON output work.
7. `--raw` returns original redacted command output.
8. Metrics show original lines, optimized lines, bytes, and reduction.
9. Unit tests pass.
