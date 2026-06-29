# Curl, GitHub CLI, ESLint & Database Optimizers Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add 4 specialized optimizers for HTTP/curl responses, GitHub CLI output, ESLint linting results, and database CLI output (psql, mysql, sqlplus).

**Architecture:** Same pattern as the previous 7 optimizers already in the project. Add 4 new `InputType` values, extend `InputDetector.detect()` with command-prefix detection, create 4 optimizer classes, register in `CtxCommand.defaultEngine()`. No changes to `OptimizerEngine`, `ClaudeHookAdapter`, or existing optimizers.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ — no new dependencies.

## Global Constraints

- All optimizers implement `com.company.ctx.optimizers.Optimizer`: `supports()`, `optimize()`, `name()`
- `supports()` checks `input.inputType() == InputType.X` for the optimizer's own type only
- `optimize()` never throws — empty/bad input returns valid `OptimizationResult` with `SUCCESS`
- `OptimizationResult` 12-arg constructor: `(optimizerName, status, summary, details, rawPreview, originalLines, optimizedLines, originalBytes, optimizedBytes, findings, warnings, truncated)`
- New optimizers registered in `CtxCommand.defaultEngine()` BEFORE `JavaStacktraceOptimizer`
- `GenericOptimizer` remains last in the list
- ANSI pattern MUST be `"\\x1B\\[[;\\d]*m"` (requires real ESC byte — use `` in test string literals)
- No changes to existing optimizer behavior, tests, or `ClaudeHookAdapter`
- `catch(Throwable)` at hook boundaries must not be weakened

---

### Task 1: Detection Infrastructure

**Files:**
- Modify: `src/main/java/com/company/ctx/core/InputType.java`
- Modify: `src/main/java/com/company/ctx/core/InputDetector.java`
- Modify: `src/test/java/com/company/ctx/core/InputDetectorTest.java`

**Interfaces produced (used by Tasks 2–5):**
- `InputType.CURL`, `InputType.GH_CLI`, `InputType.ESLINT`, `InputType.DATABASE`
- `InputDetector.detect(String command, String content)` — unchanged signature, extended behaviour

- [ ] **Step 1: Add failing detection tests**

Append these test methods to the existing `InputDetectorTest` class (`src/test/java/com/company/ctx/core/InputDetectorTest.java`):

```java
@Test void curlCommand()        { assertThat(detect("curl -s https://api.example.com", "")).isEqualTo(InputType.CURL); }
@Test void wgetCommand()        { assertThat(detect("wget https://example.com/file", "")).isEqualTo(InputType.CURL); }
@Test void ghPrList()           { assertThat(detect("gh pr list", "")).isEqualTo(InputType.GH_CLI); }
@Test void ghRunView()          { assertThat(detect("gh run view 12345", "")).isEqualTo(InputType.GH_CLI); }
@Test void eslintCommand()      { assertThat(detect("eslint src/", "")).isEqualTo(InputType.ESLINT); }
@Test void npxEslintCommand()   { assertThat(detect("npx eslint src/", "")).isEqualTo(InputType.ESLINT); }
@Test void pnpmEslintCommand()  { assertThat(detect("pnpm eslint src/", "")).isEqualTo(InputType.ESLINT); }
@Test void psqlCommand()        { assertThat(detect("psql -U postgres mydb", "")).isEqualTo(InputType.DATABASE); }
@Test void mysqlCommand()       { assertThat(detect("mysql -u root mydb", "")).isEqualTo(InputType.DATABASE); }
@Test void sqlplusCommand()     { assertThat(detect("sqlplus user/pass@db", "")).isEqualTo(InputType.DATABASE); }
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=InputDetectorTest test`

Expected: compilation fails — `InputType.CURL` etc. do not exist yet.

- [ ] **Step 3: Add 4 new InputType values**

Replace the entire body of `src/main/java/com/company/ctx/core/InputType.java`:

```java
package com.company.ctx.core;

public enum InputType {
    GIT_STATUS,
    GIT_DIFF,
    MAVEN,
    LOGS,
    JAVA_STACKTRACE,
    GENERIC,
    GRADLE,
    TSC,
    JEST,
    DOCKER_COMPOSE,
    NPM_LIST,
    LS,
    GREP,
    CURL,
    GH_CLI,
    ESLINT,
    DATABASE
}
```

- [ ] **Step 4: Extend InputDetector with 4 new detection cases**

In `src/main/java/com/company/ctx/core/InputDetector.java`, add these 4 cases after the `grep`/`rg` block (line 34) and before the closing `}` of the command block:

```java
            if (cmd.startsWith("curl") || cmd.startsWith("wget"))
                return InputType.CURL;

            if (cmd.startsWith("gh ") || cmd.equals("gh"))
                return InputType.GH_CLI;

            if (first.equals("eslint"))
                return InputType.ESLINT;

            if (cmd.startsWith("psql") || cmd.startsWith("mysql") || cmd.startsWith("sqlplus"))
                return InputType.DATABASE;
```

Note: `first` is already computed by `firstMeaningfulToken(cmd)` at line 11 of the existing method, so `pnpm eslint` → first = "eslint" → `ESLINT` ✓

- [ ] **Step 5: Run detection tests**

Run: `mvn -B -Dtest=InputDetectorTest test`

Expected: all 30 tests pass (20 existing + 10 new).

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS, 167 tests passing.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/core/InputType.java \
        src/main/java/com/company/ctx/core/InputDetector.java \
        src/test/java/com/company/ctx/core/InputDetectorTest.java
git commit -m "feat: add CURL, GH_CLI, ESLINT, DATABASE input types"
```

---

### Task 2: CurlOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/http/CurlOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Create: `src/test/java/com/company/ctx/optimizers/http/CurlOptimizerTest.java`

**Interfaces consumed:** `InputType.CURL` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/http/CurlOptimizerTest.java`:

```java
package com.company.ctx.optimizers.http;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class CurlOptimizerTest {
    private final CurlOptimizer optimizer = new CurlOptimizer();

    @Test
    void supportsCurlType() {
        assertThat(optimizer.supports(input("", InputType.CURL))).isTrue();
        assertThat(optimizer.supports(input("", InputType.GREP))).isFalse();
    }

    @Test
    void jsonResponseKeepsStatusAndRelevantHeaders() {
        String output = """
                HTTP/2 200
                content-type: application/json
                content-length: 42
                date: Sat, 28 Jun 2026 00:00:00 GMT
                server: nginx
                cache-control: no-cache
                x-request-id: abc-123

                {"id": 42, "name": "Isaac"}
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = combined(result);
        assertThat(combined).contains("HTTP/2 200");
        assertThat(combined).contains("content-type: application/json");
        assertThat(combined).contains("x-request-id: abc-123");
        assertThat(combined).contains("{\"id\": 42");
        assertThat(combined).doesNotContain("date: Sat");
        assertThat(combined).doesNotContain("server: nginx");
        assertThat(combined).doesNotContain("cache-control");
    }

    @Test
    void htmlResponseReplacedWithByteCount() {
        String output = """
                HTTP/2 200
                content-type: text/html; charset=utf-8

                <!DOCTYPE html><html><body><h1>Hello</h1></body></html>
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        String combined = combined(result);
        assertThat(combined).contains("HTTP/2 200");
        assertThat(combined).contains("HTML/text response");
        assertThat(combined).doesNotContain("<!DOCTYPE");
    }

    @Test
    void status4xxIsFailure() {
        String output = """
                HTTP/1.1 404 Not Found
                content-type: application/json

                {"error": "not found"}
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("HTTP/1.1 404");
    }

    @Test
    void curlProgressLinesRemoved() {
        String output = """
                  % Total    % Received % Xferd  Average Speed   Time
                  0     0    0     0    0     0      0      0 --:--:--
                HTTP/2 200
                content-type: application/json

                {"ok": true}
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        String combined = combined(result);
        assertThat(combined).doesNotContain("% Total");
        assertThat(combined).doesNotContain("Xferd");
        assertThat(combined).contains("HTTP/2 200");
    }

    @Test
    void jsonBodyTruncatedAt50Lines() {
        StringBuilder body = new StringBuilder("HTTP/2 200\ncontent-type: application/json\n\n[\n");
        for (int i = 0; i < 60; i++) body.append("  {\"id\": ").append(i).append("},\n");
        body.append("]\n");
        var result = optimizer.optimize(input(body.toString(), InputType.CURL));

        String combined = combined(result);
        assertThat(combined).contains("more lines");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.CURL))).isNotNull();
        assertThat(optimizer.optimize(input("", InputType.CURL)).status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("curl -s https://example.com", List.of("curl", "-s", "https://example.com"),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=CurlOptimizerTest test`

Expected: compilation fails — `CurlOptimizer` does not exist.

- [ ] **Step 3: Implement CurlOptimizer**

Create `src/main/java/com/company/ctx/optimizers/http/CurlOptimizer.java`:

```java
package com.company.ctx.optimizers.http;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CurlOptimizer implements Optimizer {

    private static final Pattern ANSI        = Pattern.compile("\\x1B\\[[;\\d]*m");
    private static final Pattern STATUS_LINE = Pattern.compile("^HTTP/(\\d+\\.?\\d*)\\s+(\\d{3})(.*)$");
    private static final Pattern HEADER_LINE = Pattern.compile("^([\\w-]+):\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROGRESS    = Pattern.compile("^\\s*\\d+\\s+\\d+.*%.*$|^\\s*%\\s+Total.*$");
    private static final int MAX_BODY_LINES  = 50;

    private static final Set<String> KEEP_HEADERS = Set.of(
            "content-type", "content-length", "location", "www-authenticate",
            "x-request-id", "x-ratelimit-limit", "x-ratelimit-remaining",
            "x-ratelimit-reset", "x-rate-limit-limit", "x-rate-limit-remaining",
            "retry-after"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.CURL;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return makeResult(input, output, List.of("[empty curl response]"), List.of(), false);
        }

        // Phase 1: strip curl metadata and ANSI
        List<String> cleaned = new ArrayList<>();
        for (String line : output.lines().toList()) {
            if (PROGRESS.matcher(line.strip()).matches()) continue;
            // curl -v prefixes: "* " = connection info, "> " = request, "< " = response
            if (line.startsWith("* ") || line.startsWith("> ")) continue;
            String c = line.startsWith("< ") ? line.substring(2) : line;
            cleaned.add(ANSI.matcher(c).replaceAll(""));
        }

        // Phase 2: parse status, headers, body
        List<String> summary   = new ArrayList<>();
        List<String> details   = new ArrayList<>();
        List<String> bodyLines = new ArrayList<>();
        boolean inHeaders = false;
        boolean inBody    = false;
        boolean isJson    = false;
        String contentType = null;
        int httpStatus    = 0;

        for (String line : cleaned) {
            Matcher sm = STATUS_LINE.matcher(line.strip());
            if (sm.matches()) {
                httpStatus = Integer.parseInt(sm.group(2));
                summary.add(line.strip());
                inHeaders = true;
                inBody    = false;
                bodyLines.clear();
                continue;
            }
            if (inHeaders) {
                if (line.isBlank()) { inHeaders = false; inBody = true; continue; }
                Matcher hm = HEADER_LINE.matcher(line.strip());
                if (hm.matches()) {
                    String name  = hm.group(1).toLowerCase();
                    String value = hm.group(2);
                    boolean keep = KEEP_HEADERS.contains(name)
                            || name.startsWith("x-ratelimit")
                            || name.startsWith("x-rate-limit");
                    if (keep) details.add(line.strip());
                    if (name.equals("content-type")) contentType = value.toLowerCase();
                }
                continue;
            }
            if (inBody) {
                bodyLines.add(line);
                continue;
            }
            // Body-only mode (no -i flag, no status line encountered yet)
            bodyLines.add(line);
        }

        // Detect JSON: Content-Type header or body starts with { or [
        if (contentType != null && contentType.contains("json")) {
            isJson = true;
        } else if (!bodyLines.isEmpty()) {
            String first = bodyLines.stream().filter(l -> !l.isBlank()).findFirst().orElse("").strip();
            isJson = first.startsWith("{") || first.startsWith("[");
        }

        // Add blank separator between headers and body
        if (!details.isEmpty() && !bodyLines.isEmpty()) details.add("");

        if (isJson) {
            int shown = Math.min(bodyLines.size(), MAX_BODY_LINES);
            details.addAll(bodyLines.subList(0, shown));
            if (bodyLines.size() > MAX_BODY_LINES) {
                details.add("[... " + (bodyLines.size() - MAX_BODY_LINES) + " more lines]");
            }
        } else if (!bodyLines.isEmpty()) {
            long bytes = bodyLines.stream()
                    .mapToLong(l -> l.getBytes(StandardCharsets.UTF_8).length + 1L)
                    .sum();
            details.add("[HTML/text response — " + bytes + " bytes]");
        }

        if (summary.isEmpty()) summary.add("[curl response — no HTTP status detected]");

        return makeResult(input, output, summary, details, httpStatus >= 400);
    }

    private OptimizationResult makeResult(OptimizationInput input, String output,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "CurlOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

In `src/main/java/com/company/ctx/cli/CtxCommand.java`, add the import and insert `CurlOptimizer` in `defaultEngine()` after `GrepOptimizer`, before `JavaStacktraceOptimizer`:

```java
import com.company.ctx.optimizers.http.CurlOptimizer;
// ...
new GrepOptimizer(),
new CurlOptimizer(),          // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=CurlOptimizerTest test`

Expected: 6/6 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/http \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/http
git commit -m "feat: add CurlOptimizer"
```

---

### Task 3: GhOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/github/GhOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Create: `src/test/java/com/company/ctx/optimizers/github/GhOptimizerTest.java`

**Interfaces consumed:** `InputType.GH_CLI` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/github/GhOptimizerTest.java`:

```java
package com.company.ctx.optimizers.github;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GhOptimizerTest {
    private final GhOptimizer optimizer = new GhOptimizer();

    @Test
    void supportsGhCliType() {
        assertThat(optimizer.supports(input("gh pr list", ""))).isTrue();
        assertThat(optimizer.supports(input("curl -s url", "", InputType.CURL))).isFalse();
    }

    @Test
    void prListDropsUrlsAndAddsCount() {
        String output = """
                #42\tAdd GradleOptimizer\tOPEN\tisaac\thttps://github.com/org/repo/pull/42
                #41\tFix metrics recording\tMERGED\tisaac\thttps://github.com/org/repo/pull/41
                #40\tInitial implementation\tMERGED\tisaac\thttps://github.com/org/repo/pull/40
                """;
        var result = optimizer.optimize(input("gh pr list", output));

        String combined = combined(result);
        assertThat(combined).contains("#42");
        assertThat(combined).contains("Add GradleOptimizer");
        assertThat(combined).contains("OPEN");
        assertThat(combined).doesNotContain("https://github.com");
        assertThat(combined).contains("3");
    }

    @Test
    void runListKeepsStatusAndDropsUrls() {
        String output = """
                STATUS\tTITLE\t\tWORKFLOW\tBRANCH\t\tEVENT\tID\t\tELAPSED\tAGE
                ✓\tci / build\tMaven Build\tfeature/gradle\tpush\t1234567890\t1m30s\t2h
                ✗\tci / build\tMaven Build\tfeature/old\tpush\t1234567891\t2m10s\t1d
                """;
        var result = optimizer.optimize(input("gh run list", output));

        String combined = combined(result);
        assertThat(combined).contains("✓");
        assertThat(combined).contains("✗");
        assertThat(combined).contains("feature/gradle");
        assertThat(combined).contains("1m30s");
    }

    @Test
    void runViewKeepsOnlyFailedSteps() {
        String output = """
                ✗ main Maven Build · 1234567891
                Triggered via push about 1 day ago

                JOBS
                ✗ build (2m10s)
                  ✓ Checkout code (5s)
                  ✓ Set up JDK (10s)
                  ✗ Run tests (45s)
                    Process completed with exit code 1.
                    Error: Tests failed

                ANNOTATIONS
                build: Run tests: Process completed with exit code 1.
                """;
        var result = optimizer.optimize(input("gh run view 1234567891", output));

        String combined = combined(result);
        assertThat(combined).contains("✗ build");
        assertThat(combined).contains("✗ Run tests");
        assertThat(combined).contains("Process completed with exit code 1");
        assertThat(combined).doesNotContain("✓ Checkout code");
        assertThat(combined).doesNotContain("✓ Set up JDK");
    }

    @Test
    void unknownSubcommandPassesThrough() {
        String output = "gh: authenticated as isaac\n";
        var result = optimizer.optimize(input("gh auth status", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("gh: authenticated as isaac");
    }

    @Test
    void issueViewKeepsBodyFirst20LinesAndLast2Comments() {
        String bodyLine = "This is a body line about the issue.\n";
        StringBuilder sb = new StringBuilder("title: Fix auth bug\nstate: OPEN\nauthor: isaac\n\n");
        for (int i = 0; i < 25; i++) sb.append(bodyLine);
        sb.append("-- Comment 1 --\nOld comment, should be excluded.\n");
        sb.append("-- Comment 2 --\nSecond comment text.\n");
        sb.append("-- Comment 3 --\nThird (second-to-last) comment.\n");
        sb.append("-- Comment 4 --\nFourth (last) comment.\n");

        var result = optimizer.optimize(input("gh issue view 1", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("Fix auth bug");
        assertThat(combined).contains("more lines");  // body truncated at 20
        assertThat(combined).contains("Comment 3");   // second-to-last kept
        assertThat(combined).contains("Comment 4");   // last kept
        assertThat(combined).doesNotContain("Old comment, should be excluded");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("gh pr list", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.GH_CLI);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        List<String> args = List.of(command.split("\\s+"));
        return new OptimizationInput(command, args, content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=GhOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement GhOptimizer**

Create `src/main/java/com/company/ctx/optimizers/github/GhOptimizer.java`:

```java
package com.company.ctx.optimizers.github;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class GhOptimizer implements Optimizer {

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GH_CLI;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> args = input.args();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("[empty gh output]"), List.of(), false);
        }
        if (args.size() < 2) {
            return passThrough(input, output);
        }

        String sub1 = args.get(1);
        String sub2 = args.size() > 2 ? args.get(2) : "";

        return switch (sub1) {
            case "pr" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "pull requests");
                case "view"  -> optimizeView(input, output);
                default      -> passThrough(input, output);
            };
            case "issue" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "issues");
                case "view"  -> optimizeView(input, output);
                default      -> passThrough(input, output);
            };
            case "run" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "runs");
                case "view"  -> optimizeRunView(input, output);
                default      -> passThrough(input, output);
            };
            case "workflow" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "workflows");
                default      -> passThrough(input, output);
            };
            default -> passThrough(input, output);
        };
    }

    /** Strips URLs from list output lines and appends a count summary. */
    private OptimizationResult optimizeList(OptimizationInput input, String output, String itemLabel) {
        List<String> details = new ArrayList<>();
        int count = 0;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;
            // Skip pure-URL lines and column header separators
            if (stripped.startsWith("http://") || stripped.startsWith("https://")) continue;
            // Remove inline URLs
            String clean = stripped.replaceAll("https?://\\S+", "").strip();
            if (clean.isBlank()) continue;
            details.add(clean);
            count++;
        }

        List<String> summary = List.of(count + " " + itemLabel);
        return makeResult(input, output, summary, details, false);
    }

    /** Keeps title, state, author, and body (first 20 lines) + last 2 comments. */
    private OptimizationResult optimizeView(OptimizationInput input, String output) {
        List<String> details = new ArrayList<>();
        List<String> bodyLines = new ArrayList<>();
        boolean inBody = false;
        int commentCount = 0;
        List<String> currentComment = new ArrayList<>();
        List<List<String>> comments = new ArrayList<>();

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            // Key-value header lines (title:, state:, author:, labels:)
            if (!inBody && stripped.contains(": ") && !stripped.startsWith("--")) {
                details.add(stripped);
                if (stripped.startsWith("body:") || details.size() > 8) inBody = true;
                continue;
            }
            // Comment separator
            if (stripped.startsWith("-- Comment") || stripped.startsWith("--\n")) {
                if (!currentComment.isEmpty()) {
                    comments.add(new ArrayList<>(currentComment));
                    currentComment.clear();
                }
                commentCount++;
                continue;
            }
            if (commentCount > 0) {
                currentComment.add(stripped);
            } else if (inBody) {
                bodyLines.add(line);
            }
        }
        if (!currentComment.isEmpty()) comments.add(currentComment);

        // Body: first 20 lines
        int shown = Math.min(bodyLines.size(), 20);
        details.addAll(bodyLines.subList(0, shown));
        if (bodyLines.size() > 20) details.add("[... " + (bodyLines.size() - 20) + " more lines]");

        // Last 2 comments
        if (!comments.isEmpty()) {
            details.add("");
            int start = Math.max(0, comments.size() - 2);
            for (int i = start; i < comments.size(); i++) {
                details.add("-- Comment " + (i + 1) + " --");
                List<String> c = comments.get(i);
                int shownLines = Math.min(c.size(), 5);
                details.addAll(c.subList(0, shownLines));
                if (c.size() > 5) details.add("[... " + (c.size() - 5) + " more lines]");
            }
        }

        List<String> summary = List.of(details.isEmpty() ? "[gh view]" : details.get(0));
        return makeResult(input, output, summary, details, false);
    }

    /** Keeps failed jobs/steps and their error output; removes passing steps. */
    private OptimizationResult optimizeRunView(OptimizationInput input, String output) {
        List<String> kept = new ArrayList<>();
        boolean inFailedStep = false;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            // Top-level status line (✗ or ✓ followed by workflow name)
            if (stripped.matches("[✗✓]\\s+.+·.*")) { kept.add(stripped); continue; }
            // "Triggered via" line
            if (stripped.startsWith("Triggered via")) { kept.add(stripped); continue; }
            // JOBS / ANNOTATIONS headers
            if (stripped.equals("JOBS") || stripped.equals("ANNOTATIONS")) { kept.add(stripped); continue; }
            // Failed job/step lines
            if (stripped.startsWith("✗")) { kept.add(stripped); inFailedStep = true; continue; }
            // Passing step — skip and stop collecting error detail
            if (stripped.startsWith("✓")) { inFailedStep = false; continue; }
            // Error detail lines under a failed step
            if (inFailedStep && !stripped.isBlank()) { kept.add("  " + stripped); continue; }
            // Annotation lines (no bullet prefix)
            if (!stripped.isEmpty() && kept.stream().anyMatch(l -> l.equals("ANNOTATIONS"))) {
                kept.add(stripped);
            }
        }

        boolean failed = output.contains("✗");
        List<String> summary = List.of(failed ? "Run FAILED" : "Run succeeded");
        return makeResult(input, output, summary, kept, failed);
    }

    private OptimizationResult passThrough(OptimizationInput input, String output) {
        List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();
        List<String> summary = List.of(lines.size() + " line(s)");
        return makeResult(input, output, summary, lines, false);
    }

    private OptimizationResult makeResult(OptimizationInput input, String output,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GhOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.github.GhOptimizer;
// ...
new CurlOptimizer(),
new GhOptimizer(),            // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=GhOptimizerTest test`

Expected: 5/5 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/github \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/github
git commit -m "feat: add GhOptimizer"
```

---

### Task 4: EslintOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/lint/EslintOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Create: `src/test/java/com/company/ctx/optimizers/lint/EslintOptimizerTest.java`

**Interfaces consumed:** `InputType.ESLINT` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/lint/EslintOptimizerTest.java`:

```java
package com.company.ctx.optimizers.lint;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class EslintOptimizerTest {
    private final EslintOptimizer optimizer = new EslintOptimizer();

    @Test
    void supportsEslintType() {
        assertThat(optimizer.supports(input("", InputType.ESLINT))).isTrue();
        assertThat(optimizer.supports(input("", InputType.CURL))).isFalse();
    }

    @Test
    void zeroProblemsReturnsSuccessMessage() {
        var result = optimizer.optimize(input("", InputType.ESLINT));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(String.join("\n", result.summary())).contains("0 ESLint problems");
    }

    @Test
    void errorsGroupedByFileWithCounts() {
        String output = """

                /app/src/components/Button.tsx
                  12:5   error    'onClick' is defined but never used  no-unused-vars
                  22:3   warning  Unexpected console statement          no-console

                /app/src/api/client.ts
                   8:1   error    Dependency cycle detected             import/no-cycle

                ✖ 3 problems (2 errors, 1 warning)
                """;
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = combined(result);
        assertThat(combined).contains("Button.tsx");
        assertThat(combined).contains("client.ts");
        assertThat(combined).contains("no-unused-vars");
        assertThat(combined).contains("import/no-cycle");
        assertThat(combined).contains("2 errors");
        assertThat(combined).doesNotContain("✖ 3 problems");
    }

    @Test
    void summaryShowsTopViolatedRules() {
        String output = """
                /app/src/Foo.tsx
                  1:1  error  'x' is not defined  no-undef
                  2:1  error  'y' is not defined  no-undef
                  3:1  error  'z' is not defined  no-undef

                ✖ 3 problems (3 errors, 0 warnings)
                """;
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        String combined = combined(result);
        assertThat(combined).contains("no-undef");
        assertThat(combined).contains("3");
    }

    @Test
    void warningsOnlyIsSuccess() {
        String output = """
                /app/src/Foo.tsx
                  1:1  warning  Unexpected console statement  no-console

                ✖ 1 problem (0 errors, 1 warning)
                """;
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void ansiCodesStripped() {
        String output = "[4m/app/src/Foo.tsx[24m\n  1:1  error  bad code  no-undef\n[31m✖[39m 1 problem\n";
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        String combined = combined(result);
        assertThat(combined).doesNotContain("[4m");
        assertThat(combined).doesNotContain("[31m");
        assertThat(combined).contains("Foo.tsx");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.ESLINT))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("eslint src/", List.of("eslint", "src/"),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=EslintOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement EslintOptimizer**

Create `src/main/java/com/company/ctx/optimizers/lint/EslintOptimizer.java`:

```java
package com.company.ctx.optimizers.lint;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class EslintOptimizer implements Optimizer {

    private static final Pattern ANSI       = Pattern.compile("\\x1B\\[[;\\d]*m");
    private static final Pattern FILE_PATH  = Pattern.compile(".+\\.(js|ts|jsx|tsx|mjs|cjs|vue|svelte)$");
    private static final int MAX_MSG_LENGTH = 80;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.ESLINT;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String raw = input.combinedOutput();
        String output = ANSI.matcher(raw.isBlank() ? "" : raw).replaceAll("").strip();

        if (output.isEmpty()) return success(input);

        List<String> details = new ArrayList<>();
        Map<String, Integer> ruleCounts = new LinkedHashMap<>();
        int totalErrors = 0, totalWarnings = 0;

        String currentFile      = null;
        int    fileErrors       = 0;
        int    fileWarnings     = 0;
        List<String> fileLines  = new ArrayList<>();

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;

            // Skip ESLint footer line (✖ N problems...)
            if (stripped.startsWith("✖") || stripped.startsWith("✔") || stripped.startsWith("✓") ||
                stripped.contains(" problems") || stripped.contains(" problem (")) continue;

            // File path line
            if (FILE_PATH.matcher(stripped).matches()) {
                flushFile(currentFile, fileErrors, fileWarnings, fileLines, details);
                // Make path relative from "src/" if possible
                int srcIdx = stripped.indexOf("/src/");
                currentFile = srcIdx >= 0 ? stripped.substring(srcIdx + 1) : stripped;
                fileErrors = 0; fileWarnings = 0; fileLines = new ArrayList<>();
                continue;
            }

            // Violation line: "  12:5   error/warning   rule-id   message"
            // Split by 2+ spaces after stripping
            String[] parts = stripped.split("\\s{2,}");
            if (parts.length >= 3 && (parts[1].equals("error") || parts[1].equals("warning"))) {
                String pos      = parts[0];
                String severity = parts[1];
                String rest     = parts.length > 3
                        ? String.join("  ", Arrays.copyOfRange(parts, 2, parts.length - 1))
                        : (parts.length == 3 ? parts[2] : "");
                String ruleId   = parts[parts.length - 1];

                String msg = rest.length() > MAX_MSG_LENGTH
                        ? rest.substring(0, MAX_MSG_LENGTH) + "…" : rest;
                fileLines.add(String.format("  %s  %-8s  %-25s  %s", pos, severity, ruleId, msg));
                ruleCounts.merge(ruleId, 1, Integer::sum);
                if (severity.equals("error")) { totalErrors++; fileErrors++; }
                else                          { totalWarnings++; fileWarnings++; }
            }
        }
        flushFile(currentFile, fileErrors, fileWarnings, fileLines, details);

        if (totalErrors == 0 && totalWarnings == 0) return success(input);

        String topRules = ruleCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .collect(Collectors.joining(", "));
        String summaryLine = "Summary: " + totalErrors + " error" + (totalErrors != 1 ? "s" : "")
                + ", " + totalWarnings + " warning" + (totalWarnings != 1 ? "s" : "")
                + (topRules.isEmpty() ? "" : " — top rules: " + topRules);

        List<String> summary  = List.of(summaryLine);
        String rendered       = summaryLine + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                totalErrors > 0 ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                (int) raw.lines().count(), summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private void flushFile(String file, int errors, int warnings, List<String> lines, List<String> details) {
        if (file == null || lines.isEmpty()) return;
        String header = file + "  " + errors + " error" + (errors != 1 ? "s" : "")
                + (warnings > 0 ? ", " + warnings + " warning" + (warnings != 1 ? "s" : "") : "");
        details.add(header);
        details.addAll(lines);
    }

    private OptimizationResult success(OptimizationInput input) {
        String raw = input.combinedOutput();
        String msg = "✓ 0 ESLint problems";
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(msg), List.of(), raw,
                (int) raw.lines().count(), 1,
                raw.getBytes(StandardCharsets.UTF_8).length,
                msg.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "EslintOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.lint.EslintOptimizer;
// ...
new GhOptimizer(),
new EslintOptimizer(),        // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=EslintOptimizerTest test`

Expected: 6/6 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/lint \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/lint
git commit -m "feat: add EslintOptimizer"
```

---

### Task 5: DatabaseOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/database/DatabaseOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Create: `src/test/java/com/company/ctx/optimizers/database/DatabaseOptimizerTest.java`

**Interfaces consumed:** `InputType.DATABASE` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/database/DatabaseOptimizerTest.java`:

```java
package com.company.ctx.optimizers.database;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DatabaseOptimizerTest {
    private final DatabaseOptimizer optimizer = new DatabaseOptimizer();

    @Test
    void supportsDatabaseType() {
        assertThat(optimizer.supports(input("psql -U postgres mydb", "", InputType.DATABASE))).isTrue();
        assertThat(optimizer.supports(input("eslint src/", "", InputType.ESLINT))).isFalse();
    }

    @Test
    void psqlBannerRemovedResultKept() {
        String output = """
                psql (15.3)
                SSL connection (protocol: TLSv1.3, cipher: TLS_AES_256_GCM_SHA384, bits: 256, compression: off)
                Type "help" for help.

                postgres=# select id, name from users limit 2;
                 id | name
                ----+-------
                  1 | Isaac
                  2 | Ana
                (2 rows)

                Time: 1.234 ms
                postgres=#\040
                """;
        var result = optimizer.optimize(input("psql", output, InputType.DATABASE));

        String combined = combined(result);
        assertThat(combined).contains("id | name");
        assertThat(combined).contains("Isaac");
        assertThat(combined).contains("(2 rows)");
        assertThat(combined).contains("Time: 1.234 ms");
        assertThat(combined).doesNotContain("psql (15.3)");
        assertThat(combined).doesNotContain("SSL connection");
        assertThat(combined).doesNotContain("postgres=#");
    }

    @Test
    void mysqlBannerRemovedResultKept() {
        String output = """
                Welcome to the MySQL monitor.  Commands end with ; or \\g.
                Your MySQL connection id is 10
                Server version: 8.0.33

                mysql> select id, name from users limit 2;
                +----+-------+
                | id | name  |
                +----+-------+
                |  1 | Isaac |
                |  2 | Ana   |
                +----+-------+
                2 rows in set (0.01 sec)

                mysql>
                """;
        var result = optimizer.optimize(input("mysql", output, InputType.DATABASE));

        String combined = combined(result);
        assertThat(combined).contains("| id | name  |");
        assertThat(combined).contains("Isaac");
        assertThat(combined).contains("2 rows in set");
        assertThat(combined).doesNotContain("Welcome to the MySQL");
        assertThat(combined).doesNotContain("mysql>");
    }

    @Test
    void resultsTruncatedAt20Rows() {
        StringBuilder sb = new StringBuilder();
        sb.append("postgres=# select id from generate_series(1,25) id;\n");
        sb.append(" id\n----\n");
        for (int i = 1; i <= 25; i++) sb.append("  ").append(i).append("\n");
        sb.append("(25 rows)\n");

        var result = optimizer.optimize(input("psql", sb.toString(), InputType.DATABASE));

        String combined = combined(result);
        assertThat(combined).contains("25 rows");
        assertThat(combined).contains("more rows");
        long dataLines = combined.lines().filter(l -> l.strip().matches("\\d+")).count();
        assertThat(dataLines).isLessThanOrEqualTo(20);
    }

    @Test
    void errorLinesAreKeptAndStatusIsFailed() {
        String output = """
                psql (15.3)
                postgres=# select * from nonexistent;
                ERROR:  relation "nonexistent" does not exist
                LINE 1: select * from nonexistent;
                """;
        var result = optimizer.optimize(input("psql", output, InputType.DATABASE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("ERROR:");
        assertThat(combined(result)).doesNotContain("psql (15.3)");
    }

    @Test
    void oracleErrorKept() {
        String output = """
                SQL*Plus: Release 21.0.0.0.0
                Copyright (c) 1982, 2021, Oracle.
                Connected to: Oracle Database 19c

                SQL> SELECT * FROM nonexistent;
                ORA-00942: table or view does not exist
                """;
        var result = optimizer.optimize(input("sqlplus", output, InputType.DATABASE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("ORA-00942");
        assertThat(combined(result)).doesNotContain("SQL*Plus: Release");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("psql", "", InputType.DATABASE))).isNotNull();
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=DatabaseOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement DatabaseOptimizer**

Create `src/main/java/com/company/ctx/optimizers/database/DatabaseOptimizer.java`:

```java
package com.company.ctx.optimizers.database;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

public final class DatabaseOptimizer implements Optimizer {

    private static final int MAX_ROWS = 20;

    // Prompt patterns: "postgres=# ", "mysql> ", "SQL> ", "mydb=> "
    private static final Pattern PROMPT = Pattern.compile(
            "^([\\w\\-]+=?[#>]|SQL>)\\s*");

    // Row count lines
    private static final Pattern ROW_COUNT = Pattern.compile(
            "^\\((\\d+) rows?\\)$|^(\\d+) rows? in set.*|^(\\d+) rows? selected\\.?$",
            Pattern.CASE_INSENSITIVE);

    // Timing lines
    private static final Pattern TIMING = Pattern.compile(
            "^(Time:|Elapsed:).*", Pattern.CASE_INSENSITIVE);

    // Error lines for all three dialects
    private static final Pattern ERROR_LINE = Pattern.compile(
            "^(ERROR|FATAL|PANIC):\\s+.*|^ORA-\\d+:.*", Pattern.CASE_INSENSITIVE);

    // Table separator lines (psql: "----+----", mysql: "+----+----+")
    private static final Pattern SEPARATOR = Pattern.compile("^[\\-+|]+[\\-+| ]*$");

    // Welcome banner prefixes to suppress
    private static final Set<String> BANNER_STARTS = Set.of(
            "psql (", "SSL connection", "Type \"help\"", "Type 'help'",
            "Welcome to the MySQL", "Your MySQL connection", "Server version:",
            "Connection id:", "Current database:", "mysql  Ver",
            "SQL*Plus:", "Connected to:", "Oracle Database", "Copyright (c)"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.DATABASE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return makeResult(input, output, List.of("[no database output]"), List.of(), false);
        }

        List<String> kept     = new ArrayList<>();
        List<String> errors   = new ArrayList<>();
        boolean hasError      = false;
        boolean inResultSet   = false;
        boolean pastSeparator = false;
        int dataRows          = 0;
        int skippedRows       = 0;

        for (String line : output.lines().toList()) {
            // Strip prompt prefix then re-strip
            String stripped = PROMPT.matcher(line.strip()).replaceFirst("").strip();
            if (stripped.isBlank()) continue;

            // Banner lines
            if (BANNER_STARTS.stream().anyMatch(stripped::startsWith)) continue;

            // Error lines — always kept, collected separately
            if (ERROR_LINE.matcher(stripped).matches()) {
                errors.add(stripped);
                hasError = true;
                continue;
            }

            // Row count line — closes the result set
            if (ROW_COUNT.matcher(stripped).find()) {
                if (skippedRows > 0) kept.add("[... " + skippedRows + " more rows]");
                kept.add(stripped);
                inResultSet = false; pastSeparator = false; dataRows = 0; skippedRows = 0;
                continue;
            }

            // Timing line
            if (TIMING.matcher(stripped).matches()) { kept.add(stripped); continue; }

            // Separator line (---- or +----+)
            if (SEPARATOR.matcher(stripped).matches()) {
                kept.add(stripped);
                pastSeparator = true;
                inResultSet   = true;
                continue;
            }

            // Data rows (after first separator)
            if (inResultSet && pastSeparator) {
                if (dataRows < MAX_ROWS) { kept.add(stripped); dataRows++; }
                else                     { skippedRows++; }
                continue;
            }

            // Everything else: column headers, echoed SQL queries
            kept.add(stripped);
        }

        // Append errors after result set content
        kept.addAll(errors);

        if (kept.isEmpty()) kept.add("[no output]");

        List<String> summary = List.of(
                hasError ? "Database ERROR" : "Query OK"
        );
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", kept);
        return makeResult(input, output, summary, kept, hasError);
    }

    private OptimizationResult makeResult(OptimizationInput input, String output,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "DatabaseOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.database.DatabaseOptimizer;
// ...
new EslintOptimizer(),
new DatabaseOptimizer(),      // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=DatabaseOptimizerTest test`

Expected: 6/6 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS, all tests passing.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/database \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/database
git commit -m "feat: add DatabaseOptimizer"
```
