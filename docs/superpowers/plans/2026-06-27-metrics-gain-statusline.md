# Metrics, Gain, and Status Line Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Persist 15 days of optimization metrics in SQLite, expose `gain` reports, and optionally compose CTX savings into Claude Code's status line.

**Architecture:** A metrics repository owns SQLite schema, writes, retention, and aggregate queries. Claude hook processing records exact before/after payload sizes through a failure-isolated recorder; CLI report and status-line services read the repository. The installer manages status-line composition and restores prior configuration on uninstall.

**Tech Stack:** Java 21, Maven, Picocli 4.7.6, Jackson 2.17.1, Xerial sqlite-jdbc 3.53.2.0, JUnit 5, AssertJ

## Global Constraints

- Retain metrics for exactly 15 days.
- Never store command text, paths, prompts, code, output, secrets, usernames, or hostnames.
- Measure UTF-8 bytes and actual lines from the original and exact replacement payloads.
- Metrics failures must never block or alter Claude hook output.
- Preserve an existing Claude Code status line unless the user explicitly approves composition.
- Keep one universal Java 21 JAR for Windows, Linux, and macOS.

---

### Task 1: SQLite Packaging and Repository

**Files:**
- Modify: `pom.xml`
- Modify: `src/main/java/com/company/ctx/install/PlatformPaths.java`
- Create: `src/main/java/com/company/ctx/metrics/OptimizationMetric.java`
- Create: `src/main/java/com/company/ctx/metrics/GainSummary.java`
- Create: `src/main/java/com/company/ctx/metrics/DailyGain.java`
- Create: `src/main/java/com/company/ctx/metrics/MetricsRepository.java`
- Create: `src/main/java/com/company/ctx/metrics/SqliteMetricsRepository.java`
- Test: `src/test/java/com/company/ctx/metrics/SqliteMetricsRepositoryTest.java`

**Interfaces:**
- `OptimizationMetric(Instant occurredAt, String sessionId, String optimizer, long originalBytes, long optimizedBytes, int originalLines, int optimizedLines)`.
- `MetricsRepository.record(OptimizationMetric metric)`.
- `MetricsRepository.summary(Instant since, String sessionId)` where null session means all sessions.
- `MetricsRepository.daily(Instant since)` and `recent(Instant since, int limit)`.
- `MetricsRepository.purgeOlderThan(Instant cutoff)`.

- [ ] **Step 1: Write repository tests**

Create tests that initialize a temporary database, insert two sessions, verify aggregate counts and byte totals, group by local date, return recent events without command content, and delete only events older than 15 days.

```java
repository.record(new OptimizationMetric(now, "s1", "GitDiffOptimizer", 1000, 250, 100, 30));
repository.record(new OptimizationMetric(now, "s2", "LogOptimizer", 500, 100, 50, 10));
assertThat(repository.summary(now.minus(15, DAYS), null).savedBytes()).isEqualTo(1150);
assertThat(repository.summary(now.minus(15, DAYS), "s1").commandCount()).isOne();
```

- [ ] **Step 2: Verify the tests fail**

Run: `mvn -B -Dtest=SqliteMetricsRepositoryTest test`

Expected: test compilation fails because the metrics classes do not exist.

- [ ] **Step 3: Add SQLite dependency and shaded service discovery**

Add `org.xerial:sqlite-jdbc:3.53.2.0` and an `AppendingTransformer` for `META-INF/services/java.sql.Driver`. Extend `PlatformPaths` with `metricsDatabase()` returning `installDirectory.resolve("metrics.db")`.

- [ ] **Step 4: Implement schema and queries**

Use JDBC prepared statements, `PRAGMA journal_mode=WAL`, `PRAGMA busy_timeout=5000`, `PRAGMA foreign_keys=ON`, and the exact schema in the approved specification. Calculate `savedBytes` with `MAX(original_bytes - optimized_bytes, 0)`.

- [ ] **Step 5: Run repository tests**

Run: `mvn -B -Dtest=SqliteMetricsRepositoryTest test`

Expected: all repository tests pass.

- [ ] **Step 6: Commit**

```bash
git add pom.xml src/main/java/com/company/ctx/install/PlatformPaths.java src/main/java/com/company/ctx/metrics src/test/java/com/company/ctx/metrics
git commit -m "feat: persist optimization metrics in sqlite"
```

### Task 2: Hook Metrics Recording and Retention

**Files:**
- Create: `src/main/java/com/company/ctx/metrics/MetricsRecorder.java`
- Modify: `src/main/java/com/company/ctx/claude/ClaudeHookAdapter.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Modify: `src/test/java/com/company/ctx/claude/ClaudeHookAdapterTest.java`
- Test: `src/test/java/com/company/ctx/metrics/MetricsRecorderTest.java`

**Interfaces:**
- `MetricsRecorder.record(String sessionId, OptimizationResult result, String originalPayload, String replacementPayload)`.
- `MetricsRecorder` accepts a `MetricsRepository`, `Clock`, and diagnostic `Consumer<String>`.
- `ClaudeHookAdapter` accepts a recorder and invokes it only after constructing final `updatedToolOutput.stdout`.

- [ ] **Step 1: Write failing measurement tests**

Verify UTF-8 byte counts using non-ASCII text, actual line counts, session ID propagation, daily cleanup throttling, and failure isolation:

```java
recorder.record("session-1", result, "á\nβ\n", "resumen\n");
assertThat(saved.originalBytes()).isEqualTo("á\nβ\n".getBytes(UTF_8).length);
```

Add an adapter test where the repository throws and assert valid `updatedToolOutput` is still returned.

- [ ] **Step 2: Verify red state**

Run: `mvn -B "-Dtest=MetricsRecorderTest,ClaudeHookAdapterTest" test`

Expected: compilation or assertions fail because recording is absent.

- [ ] **Step 3: Implement recorder and adapter integration**

Original payload is `stdout + stderr`; replacement payload is the exact rendered string assigned to `updatedToolOutput.stdout`. Clamp neither stored size; clamping occurs only in reports. Catch metrics exceptions at the adapter boundary and write one concise stderr diagnostic.

- [ ] **Step 4: Run focused tests and commit**

Run: `mvn -B "-Dtest=MetricsRecorderTest,ClaudeHookAdapterTest" test`

```bash
git add src/main/java/com/company/ctx/metrics src/main/java/com/company/ctx/claude src/main/java/com/company/ctx/cli src/test/java/com/company/ctx/metrics src/test/java/com/company/ctx/claude
git commit -m "feat: record claude hook savings"
```

### Task 3: Gain Reports

**Files:**
- Create: `src/main/java/com/company/ctx/metrics/GainReportRenderer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Create: `src/test/java/com/company/ctx/metrics/GainReportRendererTest.java`
- Modify: `src/test/java/com/company/ctx/cli/CliCommandTest.java`

**Interfaces:**
- CLI: `gain`, `gain --session --session-id <id>`, `gain --daily`, `gain --history`, and `gain --json`.
- `GainReportRenderer.summary`, `daily`, and `history` each support text and JSON output.

- [ ] **Step 1: Write failing renderer and CLI tests**

Assert text includes command count, original bytes, optimized bytes, saved bytes, and percentage. Assert JSON parses and uses stable field names. Assert `--session` without `--session-id` exits with code 2.

- [ ] **Step 2: Verify red state**

Run: `mvn -B "-Dtest=GainReportRendererTest,CliCommandTest" test`

- [ ] **Step 3: Implement gain command**

Use a 15-day cutoff from the injected clock. Format byte units deterministically with `Locale.ROOT`. `--daily`, `--history`, and `--session` are mutually exclusive report selectors; `--json` is an independent format flag.

- [ ] **Step 4: Run tests and commit**

Run: `mvn -B "-Dtest=GainReportRendererTest,CliCommandTest" test`

```bash
git add src/main/java/com/company/ctx/metrics src/main/java/com/company/ctx/cli src/test/java/com/company/ctx/metrics src/test/java/com/company/ctx/cli
git commit -m "feat: add gain analytics command"
```

### Task 4: Status-Line Renderer and Delegate

**Files:**
- Create: `src/main/java/com/company/ctx/statusline/StatusLineService.java`
- Create: `src/main/java/com/company/ctx/statusline/StatusLineDelegate.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/statusline/StatusLineServiceTest.java`
- Modify: `src/test/java/com/company/ctx/cli/CliCommandTest.java`

**Interfaces:**
- `StatusLineService.render(String claudeSessionJson)` returns one or more display lines.
- `StatusLineDelegate.execute(JsonNode originalStatusLine, String stdinJson)` returns captured text and never throws to the caller.
- CLI: `statusline` reads Claude JSON from stdin.

- [ ] **Step 1: Write failing status-line tests**

Cover empty session, populated session, exact two-line composition, delegate failure, malformed stdin, and recursion rejection.

```text
[Opus] project | context 32%
CTX | 14 cmds | 184 KB -> 42 KB | ahorro 77%
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B "-Dtest=StatusLineServiceTest,CliCommandTest" test`

- [ ] **Step 3: Implement service and CLI**

Read `session_id` with Jackson, query only that session, execute the delegate with the same JSON, preserve delegate output, and append CTX on a new line. Return `CTX | sin comandos optimizados` when no rows exist.

- [ ] **Step 4: Run tests and commit**

Run: `mvn -B "-Dtest=StatusLineServiceTest,CliCommandTest" test`

```bash
git add src/main/java/com/company/ctx/statusline src/main/java/com/company/ctx/cli src/test/java/com/company/ctx/statusline src/test/java/com/company/ctx/cli
git commit -m "feat: render session savings in status line"
```

### Task 5: Installer Composition and Restoration

**Files:**
- Create: `src/main/java/com/company/ctx/install/StatusLineMode.java`
- Modify: `src/main/java/com/company/ctx/install/ClaudeGlobalInstaller.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Modify: `src/test/java/com/company/ctx/install/ClaudeGlobalInstallerTest.java`
- Modify: `src/test/java/com/company/ctx/cli/CliCommandTest.java`

**Interfaces:**
- `StatusLineMode` values: `PROMPT`, `INSTALL`, `SKIP`.
- `ClaudeGlobalInstaller.install(StatusLineMode mode, boolean interactive, Boolean promptAnswer)`.
- CLI flags: `--statusline` and `--no-statusline`, mutually exclusive.

- [ ] **Step 1: Write failing lifecycle tests**

Cover install with no status line, decline, composition approval, non-interactive default skip, conflicting flags, idempotent reinstall, preservation of original backup, restoration on uninstall, and protection of a manually changed status line.

- [ ] **Step 2: Verify red state**

Run: `mvn -B "-Dtest=ClaudeGlobalInstallerTest,CliCommandTest" test`

- [ ] **Step 3: Implement lifecycle**

Store the complete original object at `installDirectory/statusline-backup.json`. The managed command is `java -jar <installedJar> statusline`. Only restore when the current command still matches the managed command. Keep `metrics.db` during uninstall.

- [ ] **Step 4: Run tests and commit**

Run: `mvn -B "-Dtest=ClaudeGlobalInstallerTest,CliCommandTest" test`

```bash
git add src/main/java/com/company/ctx/install src/main/java/com/company/ctx/cli src/test/java/com/company/ctx/install src/test/java/com/company/ctx/cli
git commit -m "feat: manage claude status line integration"
```

### Task 6: Documentation and Packaged-JAR Verification

**Files:**
- Modify: `README.md`
- Modify: `docs/superpowers/specs/2026-06-27-metrics-gain-statusline-design.md` only if implementation exposed a verified contract correction.

- [ ] **Step 1: Document commands and privacy contract**

Add examples for installation prompts, both flags, all `gain` modes, status-line output, 15-day retention, database locations, retained metrics on uninstall, and the guarantee that no command/output content is stored.

- [ ] **Step 2: Run full verification**

Run: `mvn -B clean package`

Expected: all tests pass and `target/ctx-optimizer.jar` is produced.

- [ ] **Step 3: Smoke-test the shaded JAR in a temporary profile**

Use an isolated `user.home` and application-data directory. Install with `--statusline`, submit two synthetic `PostToolUse` events with one session ID, run all gain reports, render status line JSON, reinstall to verify no duplicates, uninstall to verify restoration, and confirm `metrics.db` remains readable.

- [ ] **Step 4: Commit documentation**

```bash
git add README.md docs/superpowers
git commit -m "docs: explain metrics and status line"
```
