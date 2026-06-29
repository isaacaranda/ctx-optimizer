# GitLog, GitOperation, Docker, Kubectl, Find, Cat Optimizers — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add 6 specialized optimizers for git log, git operations, docker ps/images, kubectl, find, and cat — matching RTK's high-priority CLI coverage.

**Architecture:** Same pattern as the existing 17 optimizers. Add 6 new `InputType` values, extend `InputDetector.detect()` with command-prefix cases, create 6 optimizer classes in their own packages, register all 6 in `CtxCommand.defaultEngine()` before `GenericOptimizer`.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ — no new dependencies.

## Global Constraints

- All optimizers implement `com.company.ctx.optimizers.Optimizer`: `supports()`, `optimize()`, `name()`
- `supports()` checks `input.inputType() == InputType.X` for the optimizer's own type only
- `optimize()` never throws — empty/bad input returns valid `OptimizationResult` with `SUCCESS`
- `OptimizationResult` 12-arg constructor: `(optimizerName, status, summary, details, rawPreview, originalLines, optimizedLines, originalBytes, optimizedBytes, findings, warnings, truncated)`
- `rawPreview` = `input.combinedOutput()` (the raw original content)
- New optimizers registered in `CtxCommand.defaultEngine()` after `DatabaseOptimizer` and before `JavaStacktraceOptimizer`
- `GenericOptimizer` remains last in the list
- `git log` detection MUST come before the `git ` catch-all in `InputDetector`
- `docker ps` / `docker images` detection MUST come before existing `docker compose` / `docker logs` rules
- `catch(Throwable)` at hook boundaries must not be weakened
- No changes to existing optimizer behavior, tests, or `ClaudeHookAdapter`

---

### Task 1: Detection Infrastructure

**Files:**
- Modify: `src/main/java/com/company/ctx/core/InputType.java`
- Modify: `src/main/java/com/company/ctx/core/InputDetector.java`
- Modify: `src/test/java/com/company/ctx/core/InputDetectorTest.java`

**Interfaces produced (used by Tasks 2–7):**
- `InputType.GIT_LOG`, `InputType.GIT_OPERATION`, `InputType.DOCKER`, `InputType.KUBECTL`, `InputType.FIND`, `InputType.CAT`

- [ ] **Step 1: Add failing detection tests**

Append these test methods to `src/test/java/com/company/ctx/core/InputDetectorTest.java` (before the closing brace):

```java
@Test void gitLogCommand()         { assertThat(detect("git log", "")).isEqualTo(InputType.GIT_LOG); }
@Test void gitLogOneline()         { assertThat(detect("git log --oneline", "")).isEqualTo(InputType.GIT_LOG); }
@Test void gitLogGraph()           { assertThat(detect("git log --graph --oneline", "")).isEqualTo(InputType.GIT_LOG); }
@Test void gitCommitCommand()      { assertThat(detect("git commit -m \"msg\"", "")).isEqualTo(InputType.GIT_OPERATION); }
@Test void gitPushCommand()        { assertThat(detect("git push origin main", "")).isEqualTo(InputType.GIT_OPERATION); }
@Test void gitPullCommand()        { assertThat(detect("git pull", "")).isEqualTo(InputType.GIT_OPERATION); }
@Test void dockerPsCommand()       { assertThat(detect("docker ps", "")).isEqualTo(InputType.DOCKER); }
@Test void dockerPsAllCommand()    { assertThat(detect("docker ps -a", "")).isEqualTo(InputType.DOCKER); }
@Test void dockerImagesCommand()   { assertThat(detect("docker images", "")).isEqualTo(InputType.DOCKER); }
@Test void dockerImageLsCommand()  { assertThat(detect("docker image ls", "")).isEqualTo(InputType.DOCKER); }
@Test void kubectlGetPods()        { assertThat(detect("kubectl get pods", "")).isEqualTo(InputType.KUBECTL); }
@Test void kubectlLogs()           { assertThat(detect("kubectl logs my-pod", "")).isEqualTo(InputType.KUBECTL); }
@Test void findCommand()           { assertThat(detect("find . -name \"*.java\"", "")).isEqualTo(InputType.FIND); }
@Test void findBare()              { assertThat(detect("find", "")).isEqualTo(InputType.FIND); }
@Test void catCommand()            { assertThat(detect("cat application.log", "")).isEqualTo(InputType.CAT); }
@Test void catPomXml()             { assertThat(detect("cat pom.xml", "")).isEqualTo(InputType.CAT); }
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=InputDetectorTest test`

Expected: compilation fails — `InputType.GIT_LOG` etc. do not exist yet.

- [ ] **Step 3: Add 6 new InputType values**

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
    DATABASE,
    GIT_LOG,
    GIT_OPERATION,
    DOCKER,
    KUBECTL,
    FIND,
    CAT
}
```

- [ ] **Step 4: Add detection cases to InputDetector**

In `src/main/java/com/company/ctx/core/InputDetector.java`, inside the `if (!cmd.isBlank())` block, make these additions:

1. **Before** the existing `if (cmd.startsWith("git status"))` line, add:
```java
if (cmd.startsWith("git log"))    return InputType.GIT_LOG;
```

2. **After** the existing `if (cmd.startsWith("git diff"))` line, add:
```java
if (cmd.startsWith("git "))       return InputType.GIT_OPERATION;
```

3. **Before** the existing `if (cmd.startsWith("docker compose") || ...)` line, add:
```java
if (cmd.startsWith("docker ps") || cmd.startsWith("docker images")
        || cmd.startsWith("docker image")) return InputType.DOCKER;
```

4. **After** the existing `if (cmd.startsWith("grep") || ...)` line (and before the curl line), add:
```java
if (cmd.startsWith("kubectl"))    return InputType.KUBECTL;
if (cmd.equals("find") || cmd.startsWith("find ")) return InputType.FIND;
if (cmd.equals("cat")  || cmd.startsWith("cat "))  return InputType.CAT;
```

The full command-detection block should look like:
```java
if (cmd.startsWith("git log"))    return InputType.GIT_LOG;
if (cmd.startsWith("git status")) return InputType.GIT_STATUS;
if (cmd.startsWith("git diff"))   return InputType.GIT_DIFF;
if (cmd.startsWith("git "))       return InputType.GIT_OPERATION;
if (cmd.startsWith("mvn"))        return InputType.MAVEN;

if (cmd.startsWith("gradle") || cmd.startsWith("./gradlew")
        || cmd.startsWith("gradlew") || cmd.startsWith(".\\gradlew"))
    return InputType.GRADLE;

if (first.equals("tsc"))  return InputType.TSC;
if (first.equals("jest")) return InputType.JEST;

if (cmd.startsWith("docker ps") || cmd.startsWith("docker images")
        || cmd.startsWith("docker image")) return InputType.DOCKER;

if (cmd.startsWith("docker compose") || cmd.startsWith("docker-compose")
        || cmd.startsWith("docker logs"))
    return InputType.DOCKER_COMPOSE;

if (cmd.startsWith("npm list") || cmd.startsWith("npm ls")
        || cmd.startsWith("pnpm list"))
    return InputType.NPM_LIST;

if (cmd.equals("ls") || cmd.startsWith("ls ")) return InputType.LS;

if (cmd.startsWith("grep") || cmd.startsWith("rg ") || cmd.equals("rg"))
    return InputType.GREP;

if (cmd.startsWith("kubectl"))    return InputType.KUBECTL;
if (cmd.equals("find") || cmd.startsWith("find ")) return InputType.FIND;
if (cmd.equals("cat")  || cmd.startsWith("cat "))  return InputType.CAT;

if (cmd.startsWith("curl") || cmd.startsWith("wget"))
    return InputType.CURL;

if (cmd.startsWith("gh ") || cmd.equals("gh"))
    return InputType.GH_CLI;

if (first.equals("eslint"))
    return InputType.ESLINT;

if (cmd.startsWith("psql") || cmd.startsWith("mysql ") || cmd.equals("mysql")
        || cmd.startsWith("sqlplus"))
    return InputType.DATABASE;
```

- [ ] **Step 5: Verify tests pass**

Run: `mvn -B -Dtest=InputDetectorTest test`

Expected: all tests pass (currently ~47 test methods — your 16 new ones included).

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/core/InputType.java \
        src/main/java/com/company/ctx/core/InputDetector.java \
        src/test/java/com/company/ctx/core/InputDetectorTest.java
git commit -m "feat: add GIT_LOG, GIT_OPERATION, DOCKER, KUBECTL, FIND, CAT input types and detection"
```

---

### Task 2: GitLogOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/git/GitLogOptimizer.java`
- Create: `src/test/java/com/company/ctx/optimizers/git/GitLogOptimizerTest.java`

**Interfaces:**
- Consumes: `InputType.GIT_LOG` (from Task 1)
- Produces: `GitLogOptimizer` class usable in Task 8

- [ ] **Step 1: Write the failing tests**

Create `src/test/java/com/company/ctx/optimizers/git/GitLogOptimizerTest.java`:

```java
package com.company.ctx.optimizers.git;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitLogOptimizerTest {
    private final GitLogOptimizer optimizer = new GitLogOptimizer();

    @Test
    void supportsGitLogType() {
        assertThat(optimizer.supports(input("git log", ""))).isTrue();
        assertThat(optimizer.supports(input("git diff", "", InputType.GIT_DIFF))).isFalse();
    }

    @Test
    void verboseLogCondensesToOneLinePerCommit() {
        String log = """
                commit abc1234567890abcdef1234567890abcdef123456
                Author: Isaac Aranda <i@example.com>
                Date:   Mon Jun 29 10:00:00 2026 -0400

                    feat: add LogOptimizer JSON support

                commit def5678901234567890abcdef1234567890abcde
                Author: Isaac Aranda <i@example.com>
                Date:   Sun Jun 28 09:00:00 2026 -0400

                    fix: mysql detection false positive

                """;

        var result = optimizer.optimize(input("git log", log));

        String combined = combined(result);
        assertThat(combined).contains("abc1234");
        assertThat(combined).contains("2026-06-29");
        assertThat(combined).contains("Isaac Aranda");
        assertThat(combined).contains("feat: add LogOptimizer JSON support");
        assertThat(combined).contains("def5678");
        assertThat(combined).contains("2026-06-28");
        assertThat(combined).contains("fix: mysql detection false positive");
        // Full hash must not appear
        assertThat(combined).doesNotContain("abc1234567890abcdef");
        // Email must not appear
        assertThat(combined).doesNotContain("i@example.com");
    }

    @Test
    void onelineFormatPassesThroughWithSummary() {
        String log = """
                abc1234 feat: add LogOptimizer JSON support
                def5678 fix: mysql detection false positive
                """;

        var result = optimizer.optimize(input("git log --oneline", log));

        String combined = combined(result);
        assertThat(combined).contains("abc1234");
        assertThat(combined).contains("feat: add LogOptimizer JSON support");
        assertThat(combined).contains("2 commits");
    }

    @Test
    void caps50CommitsAddsMoreNotice() {
        StringBuilder log = new StringBuilder();
        for (int i = 1; i <= 60; i++) {
            String hash = String.format("%040x", i);
            log.append("commit ").append(hash).append("\n");
            log.append("Author: Dev User <dev@example.com>\n");
            log.append("Date:   Mon Jun 01 10:00:00 2026 -0400\n\n");
            log.append("    fix: commit number ").append(i).append("\n\n");
        }

        var result = optimizer.optimize(input("git log", log.toString()));

        String combined = combined(result);
        assertThat(combined).contains("[... 10 more commits]");
        // Should show 50 commits
        long commitLines = combined.lines()
                .filter(l -> l.matches("\\w{7}\\s+\\d{4}-\\d{2}-\\d{2}.*"))
                .count();
        assertThat(commitLines).isEqualTo(50);
    }

    @Test
    void summaryContainsCommitCountAndDateRange() {
        String log = """
                commit abc1234567890abcdef1234567890abcdef123456
                Author: Isaac Aranda <i@example.com>
                Date:   Mon Jun 29 10:00:00 2026 -0400

                    feat: first

                commit def5678901234567890abcdef1234567890abcde
                Author: Isaac Aranda <i@example.com>
                Date:   Sun Jun 01 09:00:00 2026 -0400

                    fix: last

                """;

        var result = optimizer.optimize(input("git log", log));

        String summary = String.join("\n", result.summary());
        assertThat(summary).contains("2 commits");
        assertThat(summary).contains("2026-06-01");
        assertThat(summary).contains("2026-06-29");
    }

    @Test
    void statusIsAlwaysSuccess() {
        var result = optimizer.optimize(input("git log", ""));
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("git log", ""))).isNotNull();
    }

    @Test
    void largeLogCompressesSignificantlyWhilePreservingCommitSignals() {
        // 55 commits × 6 lines (commit + author + date + blank + subject + blank) = 330 input lines
        StringBuilder log = new StringBuilder();
        for (int i = 1; i <= 55; i++) {
            String hash = String.format("%040x", i);
            log.append("commit ").append(hash).append("\n");
            log.append("Author: Dev User <dev@example.com>\n");
            log.append("Date:   Mon Jun 0").append((i % 9) + 1).append(" 10:00:00 2026 -0400\n\n");
            log.append("    fix: commit number ").append(i).append("\n\n");
        }
        int inputLines = (int) log.toString().lines().count();

        var result = optimizer.optimize(input("git log", log.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 330 lines → ~52 output lines (50 commits + summary + cap notice): at least 5x compression
        assertThat(outputLines).isLessThan(inputLines / 5);

        String combined = combined(result);
        // First and last visible commits preserved
        assertThat(combined).contains("fix: commit number 1");
        assertThat(combined).contains("fix: commit number 50");
        // Cap notice present
        assertThat(combined).contains("more commits");
        // Summary with count
        assertThat(combined).contains("55 commits");
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.GIT_LOG);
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

Note: `OptimizationResult` must be imported — add `import com.company.ctx.core.OptimizationResult;` to the imports.

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=GitLogOptimizerTest test`

Expected: compilation fails — `GitLogOptimizer` does not exist.

- [ ] **Step 3: Implement GitLogOptimizer**

Create `src/main/java/com/company/ctx/optimizers/git/GitLogOptimizer.java`:

```java
package com.company.ctx.optimizers.git;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GitLogOptimizer implements Optimizer {

    private static final int MAX_COMMITS = 50;

    // Matches verbose "commit <40-char-hash>" lines
    private static final Pattern COMMIT_LINE = Pattern.compile("^commit ([0-9a-f]{40})$");

    // Matches "Author: Name <email>" lines
    private static final Pattern AUTHOR_LINE = Pattern.compile("^Author:\\s+(.+?)\\s+<[^>]+>$");

    // Matches "Date:   Day Mon DD HH:MM:SS YYYY TZ" lines
    private static final Pattern DATE_LINE = Pattern.compile(
            "^Date:\\s+\\w+\\s+(\\w+)\\s+(\\d+)\\s+\\d+:\\d+:\\d+\\s+(\\d{4})");

    // Month abbreviation → number map
    private static final java.util.Map<String, String> MONTH = java.util.Map.ofEntries(
            java.util.Map.entry("Jan", "01"), java.util.Map.entry("Feb", "02"),
            java.util.Map.entry("Mar", "03"), java.util.Map.entry("Apr", "04"),
            java.util.Map.entry("May", "05"), java.util.Map.entry("Jun", "06"),
            java.util.Map.entry("Jul", "07"), java.util.Map.entry("Aug", "08"),
            java.util.Map.entry("Sep", "09"), java.util.Map.entry("Oct", "10"),
            java.util.Map.entry("Nov", "11"), java.util.Map.entry("Dec", "12")
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GIT_LOG;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> lines = output.isBlank() ? List.of() : output.lines().toList();

        if (lines.isEmpty()) {
            return makeResult(input, output, List.of("0 commits"), List.of(), false);
        }

        // Detect oneline format: starts with short hash + space (no "commit " prefix)
        boolean isOneline = !lines.isEmpty() && !lines.get(0).startsWith("commit ")
                && lines.get(0).matches("[0-9a-f]{5,12} .+");

        if (isOneline) {
            return optimizeOneline(input, output, lines);
        }
        return optimizeVerbose(input, output, lines);
    }

    private OptimizationResult optimizeOneline(OptimizationInput input, String raw, List<String> lines) {
        List<String> details = new ArrayList<>();
        int count = 0;
        int skipped = 0;
        for (String line : lines) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;
            // Strip graph characters (|, *, /, \, space combos at start)
            stripped = stripped.replaceAll("^[|*/\\\\\\s]+", "").strip();
            if (stripped.isBlank()) continue;
            count++;
            if (count <= MAX_COMMITS) {
                details.add(stripped);
            } else {
                skipped++;
            }
        }
        if (skipped > 0) details.add("[... " + skipped + " more commits]");

        List<String> summary = List.of(count + " commits");
        return makeResult(input, raw, summary, details, false);
    }

    private OptimizationResult optimizeVerbose(OptimizationInput input, String raw, List<String> lines) {
        List<String> details = new ArrayList<>();
        String firstDate = null;
        String lastDate = null;
        int totalCommits = 0;
        int skipped = 0;

        // Parse commits
        String currentHash = null;
        String currentAuthor = null;
        String currentDate = null;
        boolean expectSubject = false;

        for (String line : lines) {
            Matcher commitMatcher = COMMIT_LINE.matcher(line.strip());
            if (commitMatcher.matches()) {
                // Flush previous commit
                if (currentHash != null) {
                    totalCommits++;
                    String isoDate = currentDate != null ? currentDate : "????-??-??";
                    if (lastDate == null) lastDate = isoDate;
                    if (totalCommits <= MAX_COMMITS) {
                        details.add(currentHash + "  " + isoDate + "  "
                                + (currentAuthor != null ? currentAuthor : "Unknown") + "  [no subject]");
                    } else {
                        skipped++;
                    }
                    firstDate = isoDate;
                }
                currentHash = commitMatcher.group(1).substring(0, 7);
                currentAuthor = null;
                currentDate = null;
                expectSubject = false;
                continue;
            }

            if (currentHash == null) continue;

            Matcher authorMatcher = AUTHOR_LINE.matcher(line.strip());
            if (authorMatcher.matches()) {
                currentAuthor = authorMatcher.group(1);
                continue;
            }

            Matcher dateMatcher = DATE_LINE.matcher(line.strip());
            if (dateMatcher.find()) {
                String mon = dateMatcher.group(1);
                String day = String.format("%02d", Integer.parseInt(dateMatcher.group(2)));
                String year = dateMatcher.group(3);
                currentDate = year + "-" + MONTH.getOrDefault(mon, "??") + "-" + day;
                expectSubject = true;
                continue;
            }

            // Subject line: first non-blank line after the blank line after Date
            if (expectSubject && !line.isBlank()) {
                String subject = line.strip();
                totalCommits++;
                String isoDate = currentDate != null ? currentDate : "????-??-??";
                if (lastDate == null) lastDate = isoDate;
                if (totalCommits <= MAX_COMMITS) {
                    details.add(currentHash + "  " + isoDate + "  "
                            + (currentAuthor != null ? currentAuthor : "Unknown") + "  " + subject);
                } else {
                    skipped++;
                }
                firstDate = isoDate;
                currentHash = null;
                expectSubject = false;
            }
        }

        // Flush last commit if subject was never found (e.g., truncated output)
        if (currentHash != null && currentDate != null) {
            totalCommits++;
            String isoDate = currentDate;
            if (lastDate == null) lastDate = isoDate;
            if (totalCommits <= MAX_COMMITS) {
                details.add(currentHash + "  " + isoDate + "  "
                        + (currentAuthor != null ? currentAuthor : "Unknown") + "  [no subject]");
            } else {
                skipped++;
            }
            firstDate = isoDate;
        }

        if (skipped > 0) details.add("[... " + skipped + " more commits]");

        String summaryStr = totalCommits + " commits";
        if (firstDate != null && lastDate != null && !firstDate.equals(lastDate)) {
            summaryStr += " | " + firstDate + " → " + lastDate;
        }
        List<String> summary = List.of(summaryStr);
        return makeResult(input, raw, summary, details, false);
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GitLogOptimizer"; }
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=GitLogOptimizerTest test`

Expected: all tests pass.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass (no regressions).

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/optimizers/git/GitLogOptimizer.java \
        src/test/java/com/company/ctx/optimizers/git/GitLogOptimizerTest.java
git commit -m "feat: add GitLogOptimizer — compact git log to one line per commit"
```

---

### Task 3: GitOperationOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/git/GitOperationOptimizer.java`
- Create: `src/test/java/com/company/ctx/optimizers/git/GitOperationOptimizerTest.java`

**Interfaces:**
- Consumes: `InputType.GIT_OPERATION` (from Task 1)
- Produces: `GitOperationOptimizer` class usable in Task 8

- [ ] **Step 1: Write the failing tests**

Create `src/test/java/com/company/ctx/optimizers/git/GitOperationOptimizerTest.java`:

```java
package com.company.ctx.optimizers.git;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitOperationOptimizerTest {
    private final GitOperationOptimizer optimizer = new GitOperationOptimizer();

    @Test
    void supportsGitOperationType() {
        assertThat(optimizer.supports(input("git commit -m \"msg\"", ""))).isTrue();
        assertThat(optimizer.supports(input("git log", "", InputType.GIT_LOG))).isFalse();
    }

    @Test
    void commitSuccessCondensedToOneLine() {
        String output = """
                [main abc1234] feat: add GitLogOptimizer
                 2 files changed, 45 insertions(+), 3 deletions(-)
                 create mode 100644 src/main/java/com/company/ctx/optimizers/git/GitLogOptimizer.java
                """;

        var result = optimizer.optimize(input("git commit -m \"feat: add GitLogOptimizer\"", output));

        String combined = combined(result);
        assertThat(combined).contains("ok commit");
        assertThat(combined).contains("abc1234");
        assertThat(combined).contains("feat: add GitLogOptimizer");
    }

    @Test
    void pushSuccessCondensedToOneLine() {
        String output = """
                Enumerating objects: 5, done.
                Counting objects: 100% (5/5), done.
                Delta compression using up to 8 threads
                Compressing objects: 100% (3/3), done.
                Writing objects: 100% (3/3), 1.23 KiB | 1.23 MiB/s, done.
                Total 3 (delta 2), reused 0 (delta 0), pack-reused 0
                remote: Resolving deltas: 100% (2/2), completed with 2 local objects.
                To github.com:company/repo.git
                   abc1234..def5678  main -> main
                """;

        var result = optimizer.optimize(input("git push origin main", output));

        String combined = combined(result);
        assertThat(combined).contains("ok push");
        assertThat(combined).contains("main");
    }

    @Test
    void conflictOutputDetectedAsFailed() {
        String output = """
                Auto-merging src/main/java/App.java
                CONFLICT (content): Merge conflict in src/main/java/App.java
                Automatic merge failed; fix conflicts and then commit the result.
                """;

        var result = optimizer.optimize(input("git pull origin main", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("CONFLICT");
    }

    @Test
    void errorOutputDetectedAsFailed() {
        String output = """
                error: failed to push some refs to 'github.com:company/repo.git'
                hint: Updates were rejected because the remote contains work that you do
                hint: not have locally.
                """;

        var result = optimizer.optimize(input("git push origin main", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
    }

    @Test
    void nothingToCommitPassesThroughAsIs() {
        String output = "On branch main\nnothing to commit, working tree clean\n";

        var result = optimizer.optimize(input("git commit", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("nothing to commit");
    }

    @Test
    void alreadyUpToDatePassesThroughAsIs() {
        String output = "Already up to date.\n";

        var result = optimizer.optimize(input("git pull", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("Already up to date");
    }

    @Test
    void pullWithNCommitsCondensed() {
        String output = """
                remote: Enumerating objects: 10, done.
                remote: Counting objects: 100% (10/10), done.
                Updating abc1234..def5678
                Fast-forward
                 src/main/java/App.java | 5 +++++
                 README.md             | 2 +-
                 2 files changed, 6 insertions(+), 1 deletion(-)
                """;

        var result = optimizer.optimize(input("git pull origin main", output));

        String combined = combined(result);
        assertThat(combined).contains("ok pull");
    }

    @Test
    void checkoutBranchCondensed() {
        String output = "Switched to branch 'feature/new-optimizer'\n";

        var result = optimizer.optimize(input("git checkout feature/new-optimizer", output));

        String combined = combined(result);
        assertThat(combined).contains("ok checkout");
        assertThat(combined).contains("feature/new-optimizer");
    }

    @Test
    void largeVerbosePushCompressesSignificantly() {
        // Typical push output: 20+ lines of progress → 1 ok line
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 15; i++) sb.append("remote: Resolving deltas: ").append(i * 6).append("% done\n");
        sb.append("To github.com:company/repo.git\n");
        sb.append("   abc1234..def5678  main -> main\n");
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("git push origin main", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 17 lines → 1-2 output lines: at least 5x compression
        assertThat(outputLines).isLessThan(inputLines / 5);
        assertThat(combined(result)).contains("ok push");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("git push", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.GIT_OPERATION);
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

Run: `mvn -B -Dtest=GitOperationOptimizerTest test`

Expected: compilation fails — `GitOperationOptimizer` does not exist.

- [ ] **Step 3: Implement GitOperationOptimizer**

Create `src/main/java/com/company/ctx/optimizers/git/GitOperationOptimizer.java`:

```java
package com.company.ctx.optimizers.git;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GitOperationOptimizer implements Optimizer {

    // Failure signals
    private static final Pattern FAILURE = Pattern.compile(
            "CONFLICT|rejected|^error:|^fatal:|^merge failed",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    // git commit success: "[branch sha] subject"
    private static final Pattern COMMIT_OK = Pattern.compile(
            "^\\[([\\w/.-]+)\\s+([0-9a-f]{5,12})\\]\\s+(.+)$");

    // git push branch line: "   abc..def  branch -> branch"
    private static final Pattern PUSH_REF = Pattern.compile(
            "\\s+([0-9a-f]+)\\.\\.([0-9a-f]+)\\s+(\\S+)\\s*->\\s*(\\S+)");

    // git pull fast-forward update line
    private static final Pattern PULL_UPDATE = Pattern.compile(
            "^Updating\\s+([0-9a-f]+)\\.\\.([0-9a-f]+)");

    // git checkout / switch
    private static final Pattern CHECKOUT_OK = Pattern.compile(
            "^(?:Switched to|Already on|Switched to a new) (?:branch|tag) '([^']+)'");

    // files-changed summary from commit/merge
    private static final Pattern FILES_CHANGED = Pattern.compile(
            "(\\d+) files? changed");

    // pass-through phrases — already minimal, keep verbatim
    private static final List<String> PASSTHROUGH = List.of(
            "nothing to commit",
            "already up to date",
            "everything up-to-date"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GIT_OPERATION;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        String lower = output.toLowerCase();

        // Check for pass-through phrases first
        for (String phrase : PASSTHROUGH) {
            if (lower.contains(phrase)) {
                // Find the actual line containing the phrase and return it
                String line = output.lines()
                        .filter(l -> l.toLowerCase().contains(phrase))
                        .findFirst().orElse(output.strip());
                return makeResult(input, output, List.of(line.strip()), false);
            }
        }

        // Detect failure
        boolean failed = FAILURE.matcher(output).find();
        if (failed) {
            // Keep first meaningful error line
            String errLine = output.lines()
                    .filter(l -> !l.isBlank())
                    .filter(l -> {
                        String s = l.toLowerCase();
                        return s.contains("conflict") || s.startsWith("error:") || s.startsWith("fatal:");
                    })
                    .findFirst()
                    .orElse(output.lines().filter(l -> !l.isBlank()).findFirst().orElse("FAILED"));
            return makeResult(input, output, List.of("FAILED: " + errLine.strip()), true);
        }

        // Determine operation from command tokens
        List<String> args = input.args();
        String op = args.size() >= 2 ? args.get(1).toLowerCase() : "";

        String condensed = switch (op) {
            case "commit" -> condensCommit(output);
            case "push"   -> condensPush(output);
            case "pull"   -> condensPull(output);
            case "fetch"  -> condensFetch(output);
            case "checkout", "switch" -> condensCheckout(output, args);
            case "merge"  -> condensMerge(output, args);
            case "rebase" -> condensRebase(output);
            case "stash"  -> condensStash(output);
            default       -> firstMeaningfulLine(output);
        };

        return makeResult(input, output, List.of(condensed), false);
    }

    private String condensCommit(String output) {
        for (String line : output.lines().toList()) {
            Matcher m = COMMIT_OK.matcher(line.strip());
            if (m.matches()) {
                String branch = m.group(1);
                String sha = m.group(2);
                String subject = m.group(3);
                Matcher fc = FILES_CHANGED.matcher(output);
                String files = fc.find() ? " | " + fc.group(0) : "";
                return "ok commit: " + subject + " (" + sha + ") on " + branch + files;
            }
        }
        return firstMeaningfulLine(output);
    }

    private String condensPush(String output) {
        Matcher m = PUSH_REF.matcher(output);
        if (m.find()) {
            return "ok push: " + m.group(3) + " → " + m.group(4)
                    + " (" + m.group(1).substring(0, Math.min(7, m.group(1).length()))
                    + ".." + m.group(2).substring(0, Math.min(7, m.group(2).length())) + ")";
        }
        if (output.toLowerCase().contains("up-to-date") || output.toLowerCase().contains("up to date")) {
            return "ok push: up to date";
        }
        return "ok push: " + firstMeaningfulLine(output);
    }

    private String condensPull(String output) {
        Matcher m = PULL_UPDATE.matcher(output);
        if (m.find()) {
            return "ok pull: updated " + m.group(1).substring(0, Math.min(7, m.group(1).length()))
                    + ".." + m.group(2).substring(0, Math.min(7, m.group(2).length()));
        }
        return "ok pull: " + firstMeaningfulLine(output);
    }

    private String condensFetch(String output) {
        if (output.isBlank()) return "ok fetch: up to date";
        return "ok fetch: " + firstMeaningfulLine(output);
    }

    private String condensCheckout(String output, List<String> args) {
        Matcher m = CHECKOUT_OK.matcher(output);
        if (m.find()) {
            return "ok checkout: " + m.group(1);
        }
        // Fall back to branch name from args
        String branch = args.size() >= 3 ? args.get(2) : "?";
        return "ok checkout: " + branch;
    }

    private String condensMerge(String output, List<String> args) {
        String branch = args.size() >= 3 ? args.get(2) : "?";
        return "ok merge: " + branch;
    }

    private String condensRebase(String output) {
        return "ok rebase: " + firstMeaningfulLine(output);
    }

    private String condensStash(String output) {
        return "ok stash: " + firstMeaningfulLine(output);
    }

    private String firstMeaningfulLine(String output) {
        return output.lines()
                .map(String::strip)
                .filter(l -> !l.isBlank())
                // Skip pure progress lines
                .filter(l -> !l.matches(".*\\d+%.*done\\.?") && !l.startsWith("remote:"))
                .findFirst()
                .orElse("[no output]");
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, boolean failed) {
        String rendered = String.join("\n", summary);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, List.of(), raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GitOperationOptimizer"; }
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=GitOperationOptimizerTest test`

Expected: all tests pass.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass.

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/optimizers/git/GitOperationOptimizer.java \
        src/test/java/com/company/ctx/optimizers/git/GitOperationOptimizerTest.java
git commit -m "feat: add GitOperationOptimizer — condense git commit/push/pull to ok lines"
```

---

### Task 4: DockerOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/docker/DockerOptimizer.java`
- Create: `src/test/java/com/company/ctx/optimizers/docker/DockerOptimizerTest.java`

**Interfaces:**
- Consumes: `InputType.DOCKER` (from Task 1)
- Produces: `DockerOptimizer` class usable in Task 8

- [ ] **Step 1: Write the failing tests**

Create `src/test/java/com/company/ctx/optimizers/docker/DockerOptimizerTest.java`:

```java
package com.company.ctx.optimizers.docker;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DockerOptimizerTest {
    private final DockerOptimizer optimizer = new DockerOptimizer();

    @Test
    void supportsDockerType() {
        assertThat(optimizer.supports(input("docker ps", ""))).isTrue();
        assertThat(optimizer.supports(input("docker compose up", "", InputType.DOCKER_COMPOSE))).isFalse();
    }

    @Test
    void psCompactOutputDropsCommandAndCreated() {
        String output = """
                CONTAINER ID   IMAGE          COMMAND                  CREATED         STATUS         PORTS                    NAMES
                a1b2c3d4e5f6   nginx:latest   "/docker-entrypoint.…"   2 hours ago     Up 2 hours     0.0.0.0:80->80/tcp       web-server
                b2c3d4e5f6a1   postgres:15    "docker-entrypoint.s…"   3 days ago      Up 3 days      0.0.0.0:5432->5432/tcp   db
                """;

        var result = optimizer.optimize(input("docker ps", output));

        String combined = combined(result);
        assertThat(combined).contains("a1b2c3d4");
        assertThat(combined).contains("nginx:latest");
        assertThat(combined).contains("web-server");
        assertThat(combined).contains(":80->80");
        // COMMAND column removed
        assertThat(combined).doesNotContain("docker-entrypoint");
        // CREATED column removed
        assertThat(combined).doesNotContain("hours ago");
        assertThat(combined).doesNotContain("days ago");
    }

    @Test
    void psAllShowsExitedContainers() {
        String output = """
                CONTAINER ID   IMAGE       COMMAND   CREATED      STATUS                    PORTS   NAMES
                c3d4e5f6a1b2   redis:7     "redis…"  5 hours ago  Exited (0) 3 hours ago            cache
                """;

        var result = optimizer.optimize(input("docker ps -a", output));

        String combined = combined(result);
        assertThat(combined).contains("c3d4e5f6");
        assertThat(combined).contains("redis:7");
        assertThat(combined).contains("Exited");
        assertThat(combined).contains("cache");
    }

    @Test
    void psBadExitCodeCausesFailedStatus() {
        String output = """
                CONTAINER ID   IMAGE       COMMAND   CREATED      STATUS                      PORTS   NAMES
                d4e5f6a1b2c3   myapp:1.0   "java…"   1 hour ago   Exited (1) 30 minutes ago           myapp
                """;

        var result = optimizer.optimize(input("docker ps -a", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("myapp");
    }

    @Test
    void psSummaryContainerCount() {
        String output = """
                CONTAINER ID   IMAGE          COMMAND   CREATED      STATUS       PORTS                  NAMES
                a1b2c3d4e5f6   nginx:latest   "ng…"     1 hour ago   Up 1 hour    0.0.0.0:80->80/tcp     web
                b2c3d4e5f6a1   postgres:15    "do…"     2 days ago   Up 2 days    0.0.0.0:5432->5432/tcp db
                c3d4e5f6a1b2   redis:7        "re…"     5 hours ago  Exited (0) 2 hours ago               cache
                """;

        var result = optimizer.optimize(input("docker ps -a", output));

        String summary = String.join("\n", result.summary());
        assertThat(summary).contains("3 containers");
        assertThat(summary).contains("2 running");
    }

    @Test
    void imagesCompactOutput() {
        String output = """
                REPOSITORY      TAG       IMAGE ID       CREATED        SIZE
                nginx           latest    abc123def456   2 days ago     142MB
                postgres        15        def456abc123   5 days ago     379MB
                redis           7         789abc123def   10 days ago    130MB
                """;

        var result = optimizer.optimize(input("docker images", output));

        String combined = combined(result);
        assertThat(combined).contains("nginx:latest");
        assertThat(combined).contains("142MB");
        assertThat(combined).contains("postgres:15");
        assertThat(combined).contains("379MB");
        // IMAGE ID removed
        assertThat(combined).doesNotContain("abc123def456");
        // CREATED removed
        assertThat(combined).doesNotContain("days ago");
    }

    @Test
    void imagesSummaryTotalSize() {
        String output = """
                REPOSITORY   TAG      IMAGE ID       CREATED     SIZE
                nginx        latest   abc123def456   2 days ago  142MB
                postgres     15       def456abc123   5 days ago  379MB
                redis        7        789abc123def   1 week ago  130MB
                """;

        var result = optimizer.optimize(input("docker images", output));

        String summary = String.join("\n", result.summary());
        assertThat(summary).contains("3 images");
        // Total = 142 + 379 + 130 = 651MB ≈ 0.6 GB
        assertThat(summary).containsPattern("\\d+(\\.\\d+)? (MB|GB)");
    }

    @Test
    void imagesWithGBSize() {
        String output = """
                REPOSITORY   TAG    IMAGE ID   CREATED    SIZE
                ubuntu       22.04  aabbccdd   1 day ago  1.2GB
                """;

        var result = optimizer.optimize(input("docker image ls", output));

        String combined = combined(result);
        assertThat(combined).contains("ubuntu:22.04");
        assertThat(combined).contains("1.2GB");
    }

    @Test
    void largeDockerPsCompressesSignificantly() {
        // 15 containers × 1 row each = 16 lines (header + 15 data)
        StringBuilder sb = new StringBuilder(
                "CONTAINER ID   IMAGE          COMMAND    CREATED      STATUS       PORTS                  NAMES\n");
        for (int i = 1; i <= 15; i++) {
            sb.append(String.format("a%011d   app:%d          \"java…\"    %d hours ago  Up %d hours  0.0.0.0:808%d->8080/tcp  app-%d%n",
                    i, i, i, i, i, i));
        }
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("docker ps", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 16 lines → ~16 compact lines + 1 summary: ratio not huge, but summary replaces header
        // At least 15 lines preserved (one per container) plus summary
        assertThat(outputLines).isGreaterThanOrEqualTo(15);
        assertThat(combined(result)).contains("15 containers");
        assertThat(combined(result)).contains("15 running");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("docker ps", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.DOCKER);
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

Run: `mvn -B -Dtest=DockerOptimizerTest test`

Expected: compilation fails — `DockerOptimizer` does not exist.

- [ ] **Step 3: Implement DockerOptimizer**

Create `src/main/java/com/company/ctx/optimizers/docker/DockerOptimizer.java`:

```java
package com.company.ctx.optimizers.docker;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DockerOptimizer implements Optimizer {

    // Failure status patterns in docker ps output
    private static final Pattern BAD_EXIT = Pattern.compile(
            "Exited \\(([1-9]\\d*)\\)|OOMKilled|Restarting",
            Pattern.CASE_INSENSITIVE);

    // Parse SIZE values for images total
    private static final Pattern SIZE_MB = Pattern.compile("(\\d+(?:\\.\\d+)?)MB");
    private static final Pattern SIZE_GB = Pattern.compile("(\\d+(?:\\.\\d+)?)GB");
    private static final Pattern SIZE_KB = Pattern.compile("(\\d+(?:\\.\\d+)?)kB", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.DOCKER;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        String cmd = input.command().toLowerCase();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("[no docker output]"), List.of(), false);
        }

        if (cmd.contains("images") || cmd.contains("image ls") || cmd.contains("image list")) {
            return optimizeImages(input, output);
        }
        return optimizePs(input, output);
    }

    private OptimizationResult optimizePs(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();
        if (lines.isEmpty()) {
            return makeResult(input, output, List.of("0 containers"), List.of(), false);
        }

        // Find header line to determine column positions
        int headerIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("CONTAINER ID")) {
                headerIdx = i;
                break;
            }
        }

        List<String> details = new ArrayList<>();
        boolean failed = false;
        int total = 0;
        int running = 0;

        for (int i = (headerIdx + 1); i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isBlank()) continue;

            // Extract columns by splitting on 2+ spaces
            String[] cols = line.split("\\s{2,}");
            // docker ps columns: [0]=ID [1]=IMAGE [2]=COMMAND [3]=CREATED [4]=STATUS [5]=PORTS [6]=NAMES
            // docker ps -a may have no PORTS when exited
            if (cols.length < 5) {
                details.add(line);
                continue;
            }

            String id = cols[0].substring(0, Math.min(12, cols[0].length()));
            String image = cols[1].split("@")[0]; // strip digest
            String status = cols[4];
            String ports = cols.length >= 6 ? cols[5] : "";
            String name = cols.length >= 7 ? cols[6] : (cols.length >= 6 ? cols[5] : "");

            // If ports column looks like a name (no ->), swap
            if (!ports.contains("->") && !ports.isBlank()) {
                name = ports;
                ports = "";
            }

            // Check for failure status
            if (BAD_EXIT.matcher(status).find()) failed = true;

            // Compact status
            String compactStatus = compactStatus(status);

            // Strip 0.0.0.0: prefix from ports
            String compactPorts = ports.replace("0.0.0.0:", "").replace(":::", "");

            total++;
            if (status.startsWith("Up")) running++;

            String row = id + "  " + image + "  " + compactStatus;
            if (!compactPorts.isBlank()) row += "  " + compactPorts;
            row += "  " + name;
            details.add(row);
        }

        int stopped = total - running;
        String summaryText = total + " containers (" + running + " running";
        if (stopped > 0) summaryText += ", " + stopped + " stopped";
        summaryText += ")";

        return makeResult(input, output, List.of(summaryText), details, failed);
    }

    private String compactStatus(String status) {
        if (status.startsWith("Up ")) return status; // already compact
        if (status.startsWith("Exited")) return "Exited";
        if (status.startsWith("Restarting")) return "Restarting";
        if (status.startsWith("Created")) return "Created";
        if (status.startsWith("Paused")) return "Paused";
        return status;
    }

    private OptimizationResult optimizeImages(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();
        List<String> details = new ArrayList<>();
        double totalMB = 0;
        int count = 0;

        for (String line : lines) {
            if (line.startsWith("REPOSITORY") || line.isBlank()) continue;

            String[] cols = line.strip().split("\\s{2,}");
            // columns: [0]=REPOSITORY [1]=TAG [2]=IMAGE ID [3]=CREATED [4]=SIZE
            if (cols.length < 5) {
                details.add(line.strip());
                continue;
            }

            String repo = cols[0];
            String tag = cols[1];
            String size = cols[4];

            String name = "<none>".equals(tag) ? repo : repo + ":" + tag;
            details.add(name + "  " + size);
            count++;

            // Accumulate total size
            Matcher gbM = SIZE_GB.matcher(size);
            if (gbM.find()) {
                totalMB += Double.parseDouble(gbM.group(1)) * 1024;
            } else {
                Matcher mbM = SIZE_MB.matcher(size);
                if (mbM.find()) {
                    totalMB += Double.parseDouble(mbM.group(1));
                } else {
                    Matcher kbM = SIZE_KB.matcher(size);
                    if (kbM.find()) totalMB += Double.parseDouble(kbM.group(1)) / 1024;
                }
            }
        }

        String sizeStr;
        if (totalMB >= 1024) {
            sizeStr = String.format("%.1f GB", totalMB / 1024);
        } else {
            sizeStr = String.format("%.0f MB", totalMB);
        }
        List<String> summary = List.of(count + " images, " + sizeStr + " total");
        return makeResult(input, output, summary, details, false);
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "DockerOptimizer"; }
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=DockerOptimizerTest test`

Expected: all tests pass.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass.

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/optimizers/docker/DockerOptimizer.java \
        src/test/java/com/company/ctx/optimizers/docker/DockerOptimizerTest.java
git commit -m "feat: add DockerOptimizer — compact docker ps/images tables with summaries"
```

---

### Task 5: KubectlOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/kubectl/KubectlOptimizer.java`
- Create: `src/test/java/com/company/ctx/optimizers/kubectl/KubectlOptimizerTest.java`

**Interfaces:**
- Consumes: `InputType.KUBECTL` (from Task 1)
- Produces: `KubectlOptimizer` class usable in Task 8

- [ ] **Step 1: Write the failing tests**

Create `src/test/java/com/company/ctx/optimizers/kubectl/KubectlOptimizerTest.java`:

```java
package com.company.ctx.optimizers.kubectl;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KubectlOptimizerTest {
    private final KubectlOptimizer optimizer = new KubectlOptimizer();

    @Test
    void supportsKubectlType() {
        assertThat(optimizer.supports(input("kubectl get pods", ""))).isTrue();
        assertThat(optimizer.supports(input("docker ps", "", InputType.DOCKER))).isFalse();
    }

    @Test
    void getPodsKeepsTableAndAddsSummary() {
        String output = """
                NAME                     READY   STATUS    RESTARTS   AGE
                web-7d9f8c-xyz           1/1     Running   0          2d
                db-6b5f7-abc             1/1     Running   0          5d
                cache-5c4d-def           0/1     Pending   0          1h
                """;

        var result = optimizer.optimize(input("kubectl get pods", output));

        String combined = combined(result);
        assertThat(combined).contains("web-7d9f8c-xyz");
        assertThat(combined).contains("Running");
        assertThat(combined).contains("Pending");
        // Summary
        assertThat(combined).containsPattern("\\d+/\\d+ pods ready|\\d+ pods");
    }

    @Test
    void getPodsFailsOnCrashLoopBackOff() {
        String output = """
                NAME            READY   STATUS             RESTARTS   AGE
                web-7d9f8c-xyz  1/1     Running            0          2d
                app-broken-123  0/1     CrashLoopBackOff   5          10m
                """;

        var result = optimizer.optimize(input("kubectl get pods", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("CrashLoopBackOff");
    }

    @Test
    void getPodsFailsOnImagePullBackOff() {
        String output = """
                NAME        READY   STATUS             RESTARTS   AGE
                broken-pod  0/1     ImagePullBackOff   0          5m
                """;

        var result = optimizer.optimize(input("kubectl get pods", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
    }

    @Test
    void logsDeduplicatesRepeatedLines() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            sb.append("2026-06-29T10:00:0").append(i % 10).append("Z INFO  Heartbeat check OK\n");
        }
        sb.append("2026-06-29T10:00:30Z ERROR Failed to connect to DB\n");
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("kubectl logs my-pod", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        String combined = combined(result);
        assertThat(combined).contains("Failed to connect to DB");
        assertThat(combined).contains("Heartbeat check OK");
        // Deduplicated: 30 identical INFO lines → 1 line + count
        assertThat(outputLines).isLessThan(inputLines / 5);
    }

    @Test
    void describeKeepsStatusAndLastEvents() {
        String output = """
                Name:         web-7d9f8c-xyz
                Namespace:    default
                Labels:       app=web
                              version=1.0
                Annotations:  deployment.kubernetes.io/revision: 3
                Status:       Running
                IP:           10.244.0.5
                Events:
                  Type     Reason          Age   From     Message
                  ----     ------          ---   ----     -------
                  Normal   Scheduled       5d    default  Successfully assigned
                  Normal   Pulled          5d    kubelet  Pulled image
                  Normal   Created         5d    kubelet  Created container
                  Normal   Started         5d    kubelet  Started container
                  Warning  BackOff         2h    kubelet  Back-off restarting failed container
                  Normal   Pulling         1h    kubelet  Pulling image
                  Warning  Failed          1h    kubelet  Failed to pull image
                  Normal   BackOff         30m   kubelet  Back-off
                  Warning  OOMKill         10m   kubelet  OOM killed
                  Normal   Started         5m    kubelet  Started container
                  Normal   Ready           1m    kubelet  Container ready
                """;

        var result = optimizer.optimize(input("kubectl describe pod web-7d9f8c-xyz", output));

        String combined = combined(result);
        // Status section kept
        assertThat(combined).contains("Status:");
        assertThat(combined).contains("Running");
        // Events section: last 10 events kept
        assertThat(combined).contains("Events:");
        assertThat(combined).contains("Container ready");
        // Labels and Annotations stripped
        assertThat(combined).doesNotContain("Labels:");
        assertThat(combined).doesNotContain("Annotations:");
    }

    @Test
    void unknownSubcommandPassesThroughWithSuccess() {
        String output = "Kubernetes control plane is running at https://127.0.0.1:6443\n";
        var result = optimizer.optimize(input("kubectl cluster-info", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("Kubernetes control plane");
    }

    @Test
    void logsCompressesSignificantlyWhilePreservingKeySignals() {
        // 50 identical INFO lines + 1 ERROR = 51 input lines
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            sb.append("2026-06-29T10:00:").append(String.format("%02d", i)).append("Z INFO  Health check passed\n");
        }
        sb.append("2026-06-29T10:00:50Z ERROR Connection refused\n");
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("kubectl logs my-pod", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        assertThat(outputLines).isLessThan(inputLines / 10);
        String combined = combined(result);
        assertThat(combined).contains("Connection refused");
        assertThat(combined).contains("Health check passed");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("kubectl get pods", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.KUBECTL);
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

Run: `mvn -B -Dtest=KubectlOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement KubectlOptimizer**

Create `src/main/java/com/company/ctx/optimizers/kubectl/KubectlOptimizer.java`:

```java
package com.company.ctx.optimizers.kubectl;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class KubectlOptimizer implements Optimizer {

    private static final int MAX_LOG_LINES = 100;
    private static final int MAX_EVENTS = 10;

    // Pod status values that trigger FAILED
    private static final Pattern POD_FAILURE = Pattern.compile(
            "CrashLoopBackOff|Error|OOMKilled|ImagePullBackOff|ErrImagePull",
            Pattern.CASE_INSENSITIVE);

    // Lines to strip from describe output
    private static final java.util.Set<String> DESCRIBE_SKIP_SECTIONS = java.util.Set.of(
            "Labels:", "Annotations:", "Selector:", "Node-Selectors:", "Tolerations:"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.KUBECTL;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> args = input.args();
        String sub = args.size() >= 2 ? args.get(1).toLowerCase() : "";

        if (output.isBlank()) {
            return makeResult(input, output, List.of("[no kubectl output]"), List.of(), false);
        }

        return switch (sub) {
            case "get"      -> optimizeGet(input, output, args);
            case "logs"     -> optimizeLogs(input, output);
            case "describe" -> optimizeDescribe(input, output);
            default         -> passThrough(input, output);
        };
    }

    private OptimizationResult optimizeGet(OptimizationInput input, String output,
                                           List<String> args) {
        String resource = args.size() >= 3 ? args.get(2).toLowerCase() : "";

        boolean checkPods = resource.startsWith("pod") || resource.equals("all");
        boolean failed = false;

        List<String> lines = output.lines().toList();
        List<String> details = new ArrayList<>(lines.size());
        int ready = 0;
        int total = 0;

        for (String line : lines) {
            if (!line.isBlank()) details.add(line);
            if (checkPods && POD_FAILURE.matcher(line).find()) failed = true;
            if (checkPods && line.matches("\\S+\\s+\\d+/\\d+\\s+Running.*")) {
                ready++;
                total++;
            } else if (checkPods && line.matches("\\S+\\s+\\d+/\\d+\\s+.*")) {
                total++;
            }
        }

        String summaryText = resource.startsWith("pod")
                ? ready + "/" + total + " pods ready"
                : details.size() + " " + resource + " items";

        return makeResult(input, output, List.of(summaryText), details, failed);
    }

    private OptimizationResult optimizeLogs(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();

        // Deduplicate: track message → first line text + count
        Map<String, String> firstLine = new LinkedHashMap<>();
        Map<String, int[]> counts = new LinkedHashMap<>();

        for (String line : lines) {
            if (line.isBlank()) continue;
            // Dedup key: strip timestamp prefix (up to first space after 'Z' or after time)
            String key = stripTimestamp(line);
            if (!firstLine.containsKey(key)) {
                firstLine.put(key, line);
                counts.put(key, new int[]{1});
            } else {
                counts.get(key)[0]++;
            }
        }

        // Collect deduplicated lines (keep last MAX_LOG_LINES)
        List<String> deduped = new ArrayList<>();
        for (Map.Entry<String, String> entry : firstLine.entrySet()) {
            int count = counts.get(entry.getKey())[0];
            String display = entry.getValue();
            if (count > 1) display += "  [x" + count + "]";
            deduped.add(display);
        }

        List<String> kept;
        if (deduped.size() <= MAX_LOG_LINES) {
            kept = deduped;
        } else {
            kept = deduped.subList(deduped.size() - MAX_LOG_LINES, deduped.size());
        }

        return makeResult(input, output, List.of(kept.size() + " log lines"), kept, false);
    }

    private String stripTimestamp(String line) {
        // ISO timestamp prefix: "2026-06-29T10:00:00Z " or "2026-06-29 10:00:00 "
        return line.replaceFirst("^\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{4})?\\s+", "");
    }

    private OptimizationResult optimizeDescribe(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();
        List<String> kept = new ArrayList<>();
        List<String> eventLines = new ArrayList<>();

        boolean inSkipSection = false;
        boolean inEvents = false;
        boolean pastEventsHeader = false;

        for (String line : lines) {
            // Detect section headers
            String stripped = line.strip();

            if (stripped.equals("Events:")) {
                inEvents = true;
                inSkipSection = false;
                kept.add(line);
                continue;
            }

            if (stripped.endsWith(":") && !stripped.startsWith(" ")) {
                inEvents = false;
                inSkipSection = DESCRIBE_SKIP_SECTIONS.stream().anyMatch(s -> stripped.startsWith(s));
            }

            if (inEvents) {
                if (!stripped.isBlank()) eventLines.add(line);
                continue;
            }

            if (!inSkipSection) kept.add(line);
        }

        // Keep last MAX_EVENTS event lines (skip header/separator)
        List<String> filteredEvents = eventLines.stream()
                .filter(l -> !l.strip().startsWith("----") && !l.strip().startsWith("Type"))
                .toList();
        int fromIdx = Math.max(0, filteredEvents.size() - MAX_EVENTS);
        kept.addAll(filteredEvents.subList(fromIdx, filteredEvents.size()));

        return makeResult(input, output, List.of("describe output"), kept, false);
    }

    private OptimizationResult passThrough(OptimizationInput input, String output) {
        List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();
        return makeResult(input, output, List.of(lines.size() + " lines"), lines, false);
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "KubectlOptimizer"; }
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=KubectlOptimizerTest test`

Expected: all tests pass.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass.

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/optimizers/kubectl/KubectlOptimizer.java \
        src/test/java/com/company/ctx/optimizers/kubectl/KubectlOptimizerTest.java
git commit -m "feat: add KubectlOptimizer — get/logs/describe with pod failure detection"
```

---

### Task 6: FindOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/filesystem/FindOptimizer.java`
- Create: `src/test/java/com/company/ctx/optimizers/filesystem/FindOptimizerTest.java`

**Interfaces:**
- Consumes: `InputType.FIND` (from Task 1)
- Produces: `FindOptimizer` class usable in Task 8

- [ ] **Step 1: Write the failing tests**

Create `src/test/java/com/company/ctx/optimizers/filesystem/FindOptimizerTest.java`:

```java
package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FindOptimizerTest {
    private final FindOptimizer optimizer = new FindOptimizer();

    @Test
    void supportsFindType() {
        assertThat(optimizer.supports(input("find . -name \"*.java\"", ""))).isTrue();
        assertThat(optimizer.supports(input("cat file.txt", "", InputType.CAT))).isFalse();
    }

    @Test
    void fewResultsListedIndividually() {
        String output = """
                ./src/main/java/App.java
                ./src/test/java/AppTest.java
                ./src/main/java/Util.java
                """;

        var result = optimizer.optimize(input("find . -name \"*.java\"", output));

        String combined = combined(result);
        assertThat(combined).contains("App.java");
        assertThat(combined).contains("AppTest.java");
        assertThat(combined).contains("Util.java");
        assertThat(combined).contains("3");
    }

    @Test
    void manyResultsGroupedByDirectory() {
        StringBuilder sb = new StringBuilder();
        // 5 files in src/main/java/com/company/ctx/core/
        for (int i = 1; i <= 5; i++) {
            sb.append("./src/main/java/com/company/ctx/core/Type").append(i).append(".java\n");
        }
        // 12 files in src/main/java/com/company/ctx/optimizers/
        for (int i = 1; i <= 12; i++) {
            sb.append("./src/main/java/com/company/ctx/optimizers/Opt").append(i).append(".java\n");
        }
        // 8 files in src/test/java/
        for (int i = 1; i <= 8; i++) {
            sb.append("./src/test/java/Test").append(i).append(".java\n");
        }

        var result = optimizer.optimize(input("find . -name \"*.java\"", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("5 files");
        assertThat(combined).contains("12 files");
        assertThat(combined).contains("8 files");
        assertThat(combined).contains("Total: 25 files");
        // Individual file names not shown when grouped
        assertThat(combined).doesNotContain("Type1.java");
    }

    @Test
    void permissionDeniedCausesFailedStatus() {
        String output = """
                find: '/etc/ssl/private': Permission denied
                ./usr/bin/openssl
                """;

        var result = optimizer.optimize(input("find / -name openssl", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("Permission denied");
    }

    @Test
    void moreDirectoriesCapAt30Groups() {
        StringBuilder sb = new StringBuilder();
        // 35 different directories × 2 files each = 70 files
        for (int d = 1; d <= 35; d++) {
            for (int f = 1; f <= 2; f++) {
                sb.append("./dir").append(d).append("/file").append(f).append(".txt\n");
            }
        }

        var result = optimizer.optimize(input("find . -name \"*.txt\"", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("Total: 70 files");
        // Cap notice present
        assertThat(combined).containsPattern("more director");
    }

    @Test
    void largeResultSetCompressesSignificantly() {
        // 25 dirs × 4 files = 100 files = 100 input lines
        StringBuilder sb = new StringBuilder();
        for (int d = 1; d <= 25; d++) {
            for (int f = 1; f <= 4; f++) {
                sb.append("./src/package").append(d).append("/File").append(f).append(".java\n");
            }
        }
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("find . -name \"*.java\"", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 100 lines → ~27 lines (25 groups + summary + total): at least 3x compression
        assertThat(outputLines).isLessThan(inputLines / 3);
        assertThat(combined(result)).contains("Total: 100 files");
        assertThat(combined(result)).contains("package1");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("find .", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.FIND);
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

Run: `mvn -B -Dtest=FindOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement FindOptimizer**

Create `src/main/java/com/company/ctx/optimizers/filesystem/FindOptimizer.java`:

```java
package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FindOptimizer implements Optimizer {

    private static final int INDIVIDUAL_THRESHOLD = 20;
    private static final int MAX_GROUPS = 30;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.FIND;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("0 files"), List.of(), false);
        }

        List<String> lines = output.lines()
                .map(String::strip)
                .filter(l -> !l.isBlank())
                .toList();

        // Check for errors
        boolean failed = lines.stream().anyMatch(l ->
                l.contains("Permission denied") || l.contains("No such file or directory"));

        // Filter out error lines for counting
        List<String> filePaths = lines.stream()
                .filter(l -> !l.startsWith("find:"))
                .toList();

        List<String> errorLines = lines.stream()
                .filter(l -> l.startsWith("find:"))
                .toList();

        int total = filePaths.size();

        List<String> details;
        if (total < INDIVIDUAL_THRESHOLD) {
            details = new ArrayList<>(filePaths);
        } else {
            details = groupByDirectory(filePaths, total);
        }

        // Prepend error lines
        if (!errorLines.isEmpty()) {
            List<String> withErrors = new ArrayList<>(errorLines);
            withErrors.addAll(details);
            details = withErrors;
        }

        List<String> summary = List.of("Total: " + total + " files");
        return makeResult(input, output, summary, details, failed);
    }

    private List<String> groupByDirectory(List<String> paths, int total) {
        // Group by parent directory
        Map<String, Integer> dirCounts = new LinkedHashMap<>();
        for (String path : paths) {
            int lastSlash = path.lastIndexOf('/');
            String dir = lastSlash > 0 ? path.substring(0, lastSlash + 1) : "./";
            dirCounts.merge(dir, 1, Integer::sum);
        }

        List<String> details = new ArrayList<>();
        int shown = 0;
        int extraDirs = 0;
        int extraFiles = 0;

        for (Map.Entry<String, Integer> entry : dirCounts.entrySet()) {
            if (shown < MAX_GROUPS) {
                String dir = entry.getKey();
                int count = entry.getValue();
                details.add(String.format("%-60s%d files", dir, count));
                shown++;
            } else {
                extraDirs++;
                extraFiles += entry.getValue();
            }
        }

        if (extraDirs > 0) {
            details.add("[... " + extraDirs + " more directories, " + extraFiles + " more files]");
        }

        return details;
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "FindOptimizer"; }
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=FindOptimizerTest test`

Expected: all tests pass.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass.

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/optimizers/filesystem/FindOptimizer.java \
        src/test/java/com/company/ctx/optimizers/filesystem/FindOptimizerTest.java
git commit -m "feat: add FindOptimizer — group find results by directory for large outputs"
```

---

### Task 7: CatOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/filesystem/CatOptimizer.java`
- Create: `src/test/java/com/company/ctx/optimizers/filesystem/CatOptimizerTest.java`

**Interfaces:**
- Consumes: `InputType.CAT` (from Task 1)
- Produces: `CatOptimizer` class usable in Task 8

- [ ] **Step 1: Write the failing tests**

Create `src/test/java/com/company/ctx/optimizers/filesystem/CatOptimizerTest.java`:

```java
package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CatOptimizerTest {
    private final CatOptimizer optimizer = new CatOptimizer();

    @Test
    void supportsCatType() {
        assertThat(optimizer.supports(input("cat pom.xml", ""))).isTrue();
        assertThat(optimizer.supports(input("find .", "", InputType.FIND))).isFalse();
    }

    @Test
    void smallFilePassesThroughUnchanged() {
        String content = """
                line 1
                line 2
                line 3
                """;

        var result = optimizer.optimize(input("cat file.txt", content));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = combined(result);
        assertThat(combined).contains("line 1");
        assertThat(combined).contains("line 2");
        assertThat(combined).contains("line 3");
    }

    @Test
    void largeFileTruncatedWithHeadAndTail() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 500; i++) {
            sb.append("line ").append(i).append(": some content here\n");
        }

        var result = optimizer.optimize(input("cat bigfile.txt", sb.toString()));

        String combined = combined(result);
        // First 30 lines kept
        assertThat(combined).contains("line 1: some content here");
        assertThat(combined).contains("line 30: some content here");
        assertThat(combined).doesNotContain("line 31: some content here");
        // Last 10 lines kept
        assertThat(combined).contains("line 491: some content here");
        assertThat(combined).contains("line 500: some content here");
        // Omission notice
        assertThat(combined).containsPattern("\\d+ lines omitted");
    }

    @Test
    void jsonContentFormattedAndTruncated() {
        StringBuilder sb = new StringBuilder("{\n");
        for (int i = 1; i <= 80; i++) {
            sb.append("  \"key").append(i).append("\": \"value").append(i).append("\",\n");
        }
        sb.append("  \"last\": \"value\"\n}\n");

        var result = optimizer.optimize(input("cat config.json", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("key1");
        assertThat(combined).containsPattern("\\d+ lines omitted|more lines");
    }

    @Test
    void binaryContentDetectedAndReplaced() {
        // Build content with null bytes (binary signal)
        StringBuilder sb = new StringBuilder("normal text line\n");
        sb.append("another line\n");
        // Add null bytes
        sb.append('\0').append('\0').append('\0').append("binary garbage\n");

        var result = optimizer.optimize(input("cat binary.bin", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("binary file");
    }

    @Test
    void summaryContainsLineCountAndSize() {
        String content = "line 1\nline 2\nline 3\n";

        var result = optimizer.optimize(input("cat file.txt", content));

        String summary = String.join("\n", result.summary());
        assertThat(summary).containsPattern("\\d+ lines");
    }

    @Test
    void statusIsAlwaysSuccess() {
        assertThat(optimizer.optimize(input("cat file.txt", "")).status())
                .isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void largeTextFileCompressesSignificantly() {
        // 500 lines of content
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 500; i++) {
            sb.append("2026-06-29 INFO  Processing request ").append(i).append(": details here\n");
        }
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("cat application.log", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 500 lines → 42 output (30 head + 10 tail + 1 omission + 1 summary): at least 10x compression
        assertThat(outputLines).isLessThan(inputLines / 10);

        String combined = combined(result);
        // First and last lines preserved
        assertThat(combined).contains("Processing request 1:");
        assertThat(combined).contains("Processing request 500:");
        assertThat(combined).containsPattern("\\d+ lines omitted");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("cat file.txt", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.CAT);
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

Run: `mvn -B -Dtest=CatOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement CatOptimizer**

Create `src/main/java/com/company/ctx/optimizers/filesystem/CatOptimizer.java`:

```java
package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class CatOptimizer implements Optimizer {

    private static final int PASSTHROUGH_THRESHOLD = 50;
    private static final int HEAD_LINES = 30;
    private static final int TAIL_LINES = 10;
    private static final int JSON_MAX_LINES = 50;
    // Fraction of non-printable chars that signals binary content
    private static final double BINARY_THRESHOLD = 0.1;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.CAT;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("0 lines, 0 B"), List.of(), false);
        }

        // Binary detection (check raw bytes)
        if (isBinary(output)) {
            int bytes = output.getBytes(StandardCharsets.UTF_8).length;
            List<String> summary = List.of("[binary file, " + bytes + " bytes]");
            return makeResult(input, output, summary, List.of(), false);
        }

        List<String> lines = output.lines().toList();
        int lineCount = lines.size();
        int byteCount = output.getBytes(StandardCharsets.UTF_8).length;
        String sizeStr = formatBytes(byteCount);

        List<String> summary = List.of(lineCount + " lines, " + sizeStr);

        // Small file: pass through
        if (lineCount < PASSTHROUGH_THRESHOLD) {
            return makeResult(input, output, summary, new ArrayList<>(lines), false);
        }

        // JSON detection: first non-blank line starts with { or [
        String firstNonBlank = lines.stream().filter(l -> !l.isBlank()).findFirst().orElse("");
        if (firstNonBlank.startsWith("{") || firstNonBlank.startsWith("[")) {
            return optimizeJson(input, output, lines, summary);
        }

        // Large text: head + tail truncation
        return optimizeHeadTail(input, output, lines, summary);
    }

    private OptimizationResult optimizeJson(OptimizationInput input, String raw,
                                            List<String> lines, List<String> summary) {
        List<String> details = new ArrayList<>();
        if (lines.size() <= JSON_MAX_LINES) {
            details.addAll(lines);
        } else {
            details.addAll(lines.subList(0, JSON_MAX_LINES));
            int omitted = lines.size() - JSON_MAX_LINES;
            details.add("[... " + omitted + " more lines omitted ...]");
        }
        return makeResult(input, raw, summary, details, false);
    }

    private OptimizationResult optimizeHeadTail(OptimizationInput input, String raw,
                                                List<String> lines, List<String> summary) {
        List<String> details = new ArrayList<>();

        int total = lines.size();
        int omitted = total - HEAD_LINES - TAIL_LINES;

        // Head
        details.addAll(lines.subList(0, HEAD_LINES));

        // Omission notice
        details.add("[... " + omitted + " lines omitted ...]");

        // Tail
        details.addAll(lines.subList(total - TAIL_LINES, total));

        return makeResult(input, raw, summary, details, true);
    }

    private boolean isBinary(String content) {
        if (content.indexOf('\0') >= 0) return true;
        long nonPrintable = content.chars()
                .filter(c -> c < 32 && c != '\n' && c != '\r' && c != '\t')
                .count();
        return content.length() > 0 && (double) nonPrintable / content.length() > BINARY_THRESHOLD;
    }

    private String formatBytes(int bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024));
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean truncated) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), truncated);
    }

    @Override
    public String name() { return "CatOptimizer"; }
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=CatOptimizerTest test`

Expected: all tests pass.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass.

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/optimizers/filesystem/CatOptimizer.java \
        src/test/java/com/company/ctx/optimizers/filesystem/CatOptimizerTest.java
git commit -m "feat: add CatOptimizer — head+tail truncation, JSON and binary detection"
```

---

### Task 8: Register All 6 Optimizers in CtxCommand

**Files:**
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`

**Interfaces:**
- Consumes: all 6 new optimizer classes from Tasks 2–7

- [ ] **Step 1: Write the failing integration test**

Append these tests to `src/test/java/com/company/ctx/cli/CliCommandTest.java` (before the closing brace):

```java
@Test
void gitLogTypeIsRecognized() {
    // InputDetector should route "git log" to GIT_LOG → GitLogOptimizer
    String log = """
            commit abc1234567890abcdef1234567890abcdef123456
            Author: Test User <test@example.com>
            Date:   Mon Jun 29 10:00:00 2026 -0400

                feat: test commit

            """;
    String output = runCtx("git log", log);
    assertThat(output).contains("feat: test commit");
    assertThat(output).doesNotContain("abc1234567890abcdef"); // full hash stripped
}

@Test
void dockerPsTypeIsRecognized() {
    String ps = "CONTAINER ID   IMAGE        COMMAND   CREATED     STATUS     PORTS   NAMES\n"
            + "a1b2c3d4e5f6   nginx:1.25   \"ng…\"     1 hour ago  Up 1 hour  :80->80  web\n";
    String output = runCtx("docker ps", ps);
    assertThat(output).contains("nginx:1.25");
    assertThat(output).doesNotContain("1 hour ago"); // CREATED stripped
}

@Test
void catTypeIsRecognized() {
    String content = "hello world\n";
    String output = runCtx("cat file.txt", content);
    assertThat(output).contains("hello world");
    assertThat(output).contains("1 lines");
}
```

Also add this helper if not already present (check the existing test file first):
```java
private String runCtx(String command, String input) {
    // Uses the existing CliCommandTest infrastructure
    // Look at the existing test methods for the correct helper pattern
}
```

**IMPORTANT:** Before adding these tests, READ the existing `CliCommandTest.java` to understand the exact helper methods available (e.g., `runOptimize`, `runHook`, etc.) and adapt the test methods to use them correctly.

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=CliCommandTest test`

Expected: the new tests fail because the optimizer classes exist but are not registered.

- [ ] **Step 3: Add imports and register optimizers in CtxCommand.java**

In `src/main/java/com/company/ctx/cli/CtxCommand.java`:

**Add these 6 import statements** after the existing optimizer imports (after `import com.company.ctx.optimizers.database.DatabaseOptimizer;`):

```java
import com.company.ctx.optimizers.git.GitLogOptimizer;
import com.company.ctx.optimizers.git.GitOperationOptimizer;
import com.company.ctx.optimizers.docker.DockerOptimizer;
import com.company.ctx.optimizers.kubectl.KubectlOptimizer;
import com.company.ctx.optimizers.filesystem.FindOptimizer;
import com.company.ctx.optimizers.filesystem.CatOptimizer;
```

**In the `defaultEngine()` method**, insert the 6 new optimizers after `new DatabaseOptimizer()` and before `new JavaStacktraceOptimizer()`:

```java
private static OptimizerEngine defaultEngine() {
    List<Optimizer> optimizers = List.of(
            new GitStatusOptimizer(),
            new GitDiffOptimizer(),
            new MavenOptimizer(),
            new GradleOptimizer(),
            new TscOptimizer(),
            new JestOptimizer(),
            new DockerComposeOptimizer(),
            new NpmListOptimizer(),
            new LsOptimizer(),
            new GrepOptimizer(),
            new CurlOptimizer(),
            new GhOptimizer(),
            new EslintOptimizer(),
            new DatabaseOptimizer(),
            new GitLogOptimizer(),
            new GitOperationOptimizer(),
            new DockerOptimizer(),
            new KubectlOptimizer(),
            new FindOptimizer(),
            new CatOptimizer(),
            new JavaStacktraceOptimizer(),
            new LogOptimizer(),
            new GenericOptimizer()
    );
    return new OptimizerEngine(optimizers, new SecretRedactor());
}
```

- [ ] **Step 4: Run tests**

Run: `mvn -B -Dtest=CliCommandTest test`

Expected: all tests pass including the new 3.

- [ ] **Step 5: Run full test suite**

Run: `mvn -B test`

Expected: all tests pass (no regressions across all test classes).

- [ ] **Step 6: Commit**

```
git add src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/cli/CliCommandTest.java
git commit -m "feat: register GitLog, GitOperation, Docker, Kubectl, Find, Cat optimizers in engine"
```

---

## Summary

8 tasks | 23 optimizer classes total after completion | ~60 new tests

Each task is independently testable. Tasks 2–7 depend only on the `InputType` values from Task 1. Task 8 depends on all 6 optimizer classes from Tasks 2–7.
