# New Optimizers Design

**Date:** 2026-06-28
**Scope:** 7 new specialized optimizers for Gradle, TypeScript, Jest, Docker Compose, npm list, ls, and grep/rg output.

## Goal

Extend ctx-optimizer to cover the most common high-noise commands in a Java/Spring Boot + TypeScript/React stack. Each optimizer reduces verbosity while preserving the information Claude needs to act.

## Architecture

### Command-Aware Detection

`InputDetector` gains command-based detection as its primary signal. `OptimizationInput` already has a `command` field; `ClaudeHookAdapter.processPost()` must populate it from `tool_input.command` in the hook JSON (currently used for security policy but not threaded into the optimization input).

Detection order:
1. If `input.command()` is non-null → match against command name table (new, takes priority)
2. If null → fall back to existing content-pattern detection (unchanged, used for manual `optimize` stdin)

Command name matching normalizes the first token: `./gradlew` → `gradle`, `gradlew.bat` → `gradle`, `npx tsc` → `tsc`, `npx jest` → `jest`, `pnpm jest` → `jest`, `docker-compose` → `docker compose`.

### New InputType Values

Added to `InputType` enum: `GRADLE`, `TSC`, `JEST`, `DOCKER_COMPOSE`, `NPM_LIST`, `LS`, `GREP`.

### Package Structure

```
src/main/java/com/company/ctx/optimizers/
├── gradle/GradleOptimizer.java         (new)
├── typescript/TscOptimizer.java        (new)
├── javascript/JestOptimizer.java       (new)
├── docker/DockerComposeOptimizer.java  (new)
├── npm/NpmListOptimizer.java           (new)
├── filesystem/LsOptimizer.java         (new)
└── search/GrepOptimizer.java           (new)
```

`OptimizerEngine` registers the new optimizers alongside the existing ones. No changes to its orchestration logic.

## Files to Create or Modify

**Modify:**
- `src/main/java/com/company/ctx/core/InputType.java` — add 7 new enum values
- `src/main/java/com/company/ctx/core/InputDetector.java` — add command-based detection
- `src/main/java/com/company/ctx/core/OptimizerEngine.java` — register new optimizers
- `src/main/java/com/company/ctx/claude/ClaudeHookAdapter.java` — populate `command` field in `OptimizationInput` from `tool_input.command`

**Create (main):**
- `src/main/java/com/company/ctx/optimizers/gradle/GradleOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/typescript/TscOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/javascript/JestOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/docker/DockerComposeOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/npm/NpmListOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/filesystem/LsOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/search/GrepOptimizer.java`

**Create (test):**
- `src/test/java/com/company/ctx/optimizers/gradle/GradleOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/typescript/TscOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/javascript/JestOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/docker/DockerComposeOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/npm/NpmListOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/filesystem/LsOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/search/GrepOptimizerTest.java`

## Optimizer Specifications

### GradleOptimizer

**Detects:** command starts with `gradle`, `./gradlew`, or `gradlew.bat`

**Keeps:**
- `BUILD SUCCESSFUL` or `BUILD FAILED` status line
- Failed task names (`:compileJava FAILED`, `:test FAILED`)
- Compilation errors in format `file.java:line: error: message`
- Test results: `X tests completed, Y failed, Z skipped`
- Exception type and message (first line only)
- First 5 frames of exception stack traces

**Removes:**
- Download progress lines (`Downloading https://...`, `Using gradle version...`)
- Successful task lines (`:processResources UP-TO-DATE`, `:classes`)
- Task timing information
- Gradle daemon and wrapper output
- Duplicate stack frames

**Output example (BUILD FAILED):**
```
BUILD FAILED

> Task :compileJava FAILED
src/main/java/com/example/Foo.java:12: error: cannot find symbol
    return bar.doSomething();

Tests: 8 passed, 2 failed
  FAILED: com.example.FooTest > shouldReturnBar
  FAILED: com.example.FooTest > shouldHandleNull
```

---

### TscOptimizer

**Detects:** command starts with `tsc`

**Keeps:**
- Errors in format `file.ts(line,col): error TSxxxx: message` — truncated to 120 characters per line
- Maximum 3 errors per file; if a file has more, appends `  ... and N more errors`
- Total error count summary

**Removes:**
- Verbose multi-line type expansion in error messages (keeps only first line of each error)
- Repeated contextual lines (`~~~~~` underlines, repeated source snippets)

**Zero-error case:** returns `✓ 0 TypeScript errors`

**Output example:**
```
TypeScript — 5 errors in 3 files

src/components/Button.tsx(14,7): error TS2345: Argument of type 'string' is not assignable...
src/components/Button.tsx(22,3): error TS2554: Expected 2 arguments, but got 1.
src/components/Button.tsx(31,9): error TS2339: Property 'onClick' does not exist on type...
src/api/client.ts(8,1): error TS2307: Cannot find module './types' or its corresponding...
src/utils/format.ts(3,14): error TS7006: Parameter 'value' implicitly has an 'any' type.
```

---

### JestOptimizer

**Detects:** command starts with `jest`, `npx jest`, or `pnpm jest`

**Keeps:**
- PASS / FAIL status per test suite file
- Names of failed tests
- First failure message and first 3 stack frames per failure (skips `node_modules/jest-*` frames)
- Totals: `X passed, Y failed, Z suites, T seconds`

**Removes:**
- Names of passing tests (`✓ should do X`)
- Coverage table (all lines starting with coverage header and rows)
- Stack frames from Jest internals (`node_modules/jest-circus`, `node_modules/jest-runtime`)
- Verbose test suite timing per file

**Output example (with failures):**
```
FAIL  src/components/Button.test.tsx
PASS  src/utils/format.test.ts

● Button › should call onClick when clicked
  Expected: true
  Received: false
  at Button.test.tsx:24:5

Tests: 1 failed, 14 passed, 2 suites, 3.2s
```

---

### DockerComposeOptimizer

**Detects:** command starts with `docker compose`, `docker-compose`, or `docker logs`

**Keeps:**
- Lines containing `ERROR` or `WARN` (case-insensitive)
- Startup confirmation lines matching: `Started`, `Listening on`, `Ready`, `Running on`, `Server started`
- Container exit events with exit codes
- Health check failures

**Removes:**
- Verbose INFO application log lines
- Repeated identical health check lines (collapses to `[N repeats]`)
- ANSI color codes
- Timestamps from individual log lines (preserves relative sequence)

**Zero-noise case:** if no ERROR/WARN and all services show startup confirmation, returns single summary line: `All services started successfully`

---

### NpmListOptimizer

**Detects:** command starts with `npm list`, `npm ls`, or `pnpm list`

**Keeps:**
- Top-level dependencies with versions (depth 0, non-indented lines)
- Vulnerability warnings (`npm warn` / `WARN`)
- Total package count

**Removes:**
- Transitive dependencies (indented lines at depth 1+)
- `npm fund` notices
- Extraneous/missing package warnings that are informational only

**Output example:**
```
my-app@1.0.0
├── react@18.2.0
├── react-dom@18.2.0
├── typescript@5.3.3
└── vite@5.1.0

4 top-level packages (148 total)
```

---

### LsOptimizer

**Detects:** command starts with `ls`

**Pass-through rule:** if output is 20 lines or fewer, return unchanged (already compact).

**For `ls -la` / `ls -l` (long format, >20 lines):**
- Keeps: filename, size (human-readable), modification date
- Removes: permission bits, hard link count, owner, group columns
- Prepends directories before files
- Appends summary: `N files, M directories`

**For plain `ls` (>20 lines):**
- Groups into columns by type: directories first, then files
- Appends count summary

---

### GrepOptimizer

**Detects:** command starts with `grep` or `rg`

**Keeps:**
- Match lines in format `file:line:content` (or `file:content` for grep without line numbers)
- Up to 1 line of context before/after each match (from `-C`/`-B`/`-A` flags)
- Total match count summary

**Removes:**
- ANSI color escape codes
- Binary file match notices (`Binary file X matches`) unless it is the only result
- Repeated context separator lines (`--`)

**Zero-match case:** returns `No matches found`

**Output example:**
```
src/api/client.ts:8:import { ApiResponse } from './types';
src/utils/format.ts:3:export function format(value: any): string {

2 matches in 2 files
```

## Testing

One test class per optimizer. Each test class covers:

1. **Happy path** — typical real-world output → verify summary present, noise absent
2. **Empty output** — no content → no exception, sensible return value
3. **`supports()` contract** — returns `true` only for its `InputType`, `false` for all others

**Type-specific cases:**

| Optimizer | Additional cases |
|---|---|
| GradleOptimizer | BUILD FAILED with compile errors; BUILD SUCCESSFUL; test failures; download lines absent |
| TscOptimizer | 0 errors → `✓` message; multiple errors grouped per file; type strings truncated at 120 chars; `> 3 errors per file` → `... and N more` |
| JestOptimizer | All passing → only totals; failures → name + 3 frames; coverage table absent; Jest-internal frames absent |
| DockerComposeOptimizer | Only ERROR/WARN/Ready kept; INFO lines absent; repeated health checks collapsed |
| NpmListOptimizer | Transitive deps absent; vulnerabilities kept; fund notices absent |
| LsOptimizer | ≤20 lines passes through unchanged; `ls -la` removes permission columns |
| GrepOptimizer | Matches present; no matches → `No matches found`; ANSI codes stripped |

**Integration test in `InputDetectorTest`:**
- `./gradlew build` → `GRADLE`
- `tsc --noEmit` → `TSC`
- `npx jest` → `JEST`
- `docker compose up` → `DOCKER_COMPOSE`
- `npm list` → `NPM_LIST`
- `ls -la` → `LS`
- `rg "import"` → `GREP`
- null command + git diff content → `GIT_DIFF` (fallback unchanged)

## Global Constraints

- All optimizers implement the existing `Optimizer` interface unchanged
- No optimizer stores or logs command text, file contents, or paths
- `GenericOptimizer` remains the fallback for unrecognized commands
- No changes to existing optimizer behavior or tests
