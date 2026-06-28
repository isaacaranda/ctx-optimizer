# New Optimizers Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add 7 specialized optimizers (Gradle, TypeScript, Jest, Docker Compose, npm list, ls, grep) and extend `InputDetector` with command-name-based detection so each optimizer is selected reliably.

**Architecture:** `InputDetector.detect(String command, String content)` already receives the command string — extend it with command-prefix matching before the existing content fallbacks. Each new optimizer implements the existing `Optimizer` interface and is registered in `CtxCommand.defaultEngine()`. No changes to `OptimizerEngine` or `OptimizationInput`.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ — same as the rest of the project. No new dependencies.

## Global Constraints

- All optimizers implement `com.company.ctx.optimizers.Optimizer` — `supports()`, `optimize()`, `name()`.
- `supports()` checks `input.inputType() == InputType.X` for the optimizer's own type only.
- `optimize()` never throws — bad input returns a valid `OptimizationResult` with `SUCCESS` status.
- No optimizer stores, logs, or returns command text, file paths, secrets, or user content in `summary` or `details` fields beyond what is necessary to describe the optimization (line counts, error counts, status).
- `OptimizationResult` constructor: `(String optimizerName, OptimizationStatus status, List<String> summary, List<String> details, String rawPreview, int originalLines, int optimizedLines, long originalBytes, long optimizedBytes, List<Finding> findings, List<String> warnings, boolean truncated)`.
- `GenericOptimizer` remains the last-resort fallback — do not remove it from `defaultEngine()`.

---

### Task 1: Detection Infrastructure

**Files:**
- Modify: `src/main/java/com/company/ctx/core/InputType.java`
- Modify: `src/main/java/com/company/ctx/core/InputDetector.java`
- Modify: `src/test/java/com/company/ctx/core/InputDetectorTest.java` (create if absent)

**Interfaces produced (used by Tasks 2–8):**
- `InputType.GRADLE`, `InputType.TSC`, `InputType.JEST`, `InputType.DOCKER_COMPOSE`, `InputType.NPM_LIST`, `InputType.LS`, `InputType.GREP`
- `InputDetector.detect(String command, String content)` — unchanged signature, extended behaviour

- [ ] **Step 1: Write failing detection tests**

Create `src/test/java/com/company/ctx/core/InputDetectorTest.java`:

```java
package com.company.ctx.core;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class InputDetectorTest {
    private final InputDetector detector = new InputDetector();

    @Test void gradleCommand()        { assertThat(detect("gradle build", "")).isEqualTo(InputType.GRADLE); }
    @Test void gradlewCommand()       { assertThat(detect("./gradlew test", "")).isEqualTo(InputType.GRADLE); }
    @Test void gradlewBat()           { assertThat(detect("gradlew.bat build", "")).isEqualTo(InputType.GRADLE); }
    @Test void tscCommand()           { assertThat(detect("tsc --noEmit", "")).isEqualTo(InputType.TSC); }
    @Test void npxTscCommand()        { assertThat(detect("npx tsc --noEmit", "")).isEqualTo(InputType.TSC); }
    @Test void jestCommand()          { assertThat(detect("jest", "")).isEqualTo(InputType.JEST); }
    @Test void npxJestCommand()       { assertThat(detect("npx jest --watch", "")).isEqualTo(InputType.JEST); }
    @Test void pnpmJestCommand()      { assertThat(detect("pnpm jest", "")).isEqualTo(InputType.JEST); }
    @Test void dockerComposeCommand() { assertThat(detect("docker compose up", "")).isEqualTo(InputType.DOCKER_COMPOSE); }
    @Test void dockerComposeOld()     { assertThat(detect("docker-compose up -d", "")).isEqualTo(InputType.DOCKER_COMPOSE); }
    @Test void dockerLogsCommand()    { assertThat(detect("docker logs myapp", "")).isEqualTo(InputType.DOCKER_COMPOSE); }
    @Test void npmListCommand()       { assertThat(detect("npm list", "")).isEqualTo(InputType.NPM_LIST); }
    @Test void npmLsCommand()         { assertThat(detect("npm ls --depth=0", "")).isEqualTo(InputType.NPM_LIST); }
    @Test void pnpmListCommand()      { assertThat(detect("pnpm list", "")).isEqualTo(InputType.NPM_LIST); }
    @Test void lsCommand()            { assertThat(detect("ls -la", "")).isEqualTo(InputType.LS); }
    @Test void grepCommand()          { assertThat(detect("grep -r foo src/", "")).isEqualTo(InputType.GREP); }
    @Test void rgCommand()            { assertThat(detect("rg \"import\"", "")).isEqualTo(InputType.GREP); }
    @Test void gitStatusUnchanged()   { assertThat(detect("git status", "")).isEqualTo(InputType.GIT_STATUS); }
    @Test void mvnUnchanged()         { assertThat(detect("mvn test", "")).isEqualTo(InputType.MAVEN); }
    @Test void nullCommandFallsBackToContent() {
        assertThat(detect(null, "diff --git a/Foo.java b/Foo.java")).isEqualTo(InputType.GIT_DIFF);
    }

    private InputType detect(String command, String content) {
        return detector.detect(command, content);
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=InputDetectorTest test`

Expected: compilation fails — `InputType.GRADLE`, `InputType.TSC`, etc. do not exist yet.

- [ ] **Step 3: Add new InputType values**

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
    GREP
}
```

- [ ] **Step 4: Extend InputDetector with command-based detection**

Replace `src/main/java/com/company/ctx/core/InputDetector.java`:

```java
package com.company.ctx.core;

public final class InputDetector {

    public InputType detect(String command, String content) {
        String cmd = command == null ? "" : command.strip();
        String body = content == null ? "" : content;

        // --- Command-based detection (primary signal) ---
        if (!cmd.isBlank()) {
            String first = firstMeaningfulToken(cmd);

            if (cmd.startsWith("git status")) return InputType.GIT_STATUS;
            if (cmd.startsWith("git diff"))   return InputType.GIT_DIFF;
            if (cmd.startsWith("mvn"))        return InputType.MAVEN;

            if (cmd.startsWith("gradle") || cmd.startsWith("./gradlew")
                    || cmd.startsWith("gradlew") || cmd.startsWith(".\\gradlew"))
                return InputType.GRADLE;

            if (first.equals("tsc"))  return InputType.TSC;
            if (first.equals("jest")) return InputType.JEST;

            if (cmd.startsWith("docker compose") || cmd.startsWith("docker-compose")
                    || cmd.startsWith("docker logs"))
                return InputType.DOCKER_COMPOSE;

            if (cmd.startsWith("npm list") || cmd.startsWith("npm ls")
                    || cmd.startsWith("pnpm list"))
                return InputType.NPM_LIST;

            if (cmd.equals("ls") || cmd.startsWith("ls ")) return InputType.LS;

            if (cmd.startsWith("grep") || cmd.startsWith("rg ") || cmd.equals("rg"))
                return InputType.GREP;
        }

        // --- Content-based fallback (unchanged) ---
        if (body.startsWith("diff --git")) return InputType.GIT_DIFF;
        if (body.contains("BUILD SUCCESS") || body.contains("BUILD FAILURE")) return InputType.MAVEN;
        if (body.contains("Exception") && body.contains("\tat ")) return InputType.JAVA_STACKTRACE;
        if (body.contains(" ERROR ") || body.contains(" WARN ")) return InputType.LOGS;
        return InputType.GENERIC;
    }

    /** "npx tsc" → "tsc", "npx jest" → "jest", everything else → first token. */
    private String firstMeaningfulToken(String command) {
        String[] tokens = command.split("\\s+");
        if (tokens.length > 1 && tokens[0].equals("npx")) return tokens[1];
        if (tokens.length > 1 && tokens[0].equals("pnpm") && !tokens[1].equals("list")) return tokens[1];
        return tokens[0];
    }
}
```

- [ ] **Step 5: Run detection tests**

Run: `mvn -B -Dtest=InputDetectorTest test`

Expected: all tests pass.

- [ ] **Step 6: Run full suite to confirm no regressions**

Run: `mvn -B test`

Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/core/InputType.java \
        src/main/java/com/company/ctx/core/InputDetector.java \
        src/test/java/com/company/ctx/core/InputDetectorTest.java
git commit -m "feat: extend input detector with command-based detection"
```

---

### Task 2: GradleOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/gradle/GradleOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java` — add to `defaultEngine()`
- Test: `src/test/java/com/company/ctx/optimizers/gradle/GradleOptimizerTest.java`

**Interfaces consumed:** `InputType.GRADLE` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/gradle/GradleOptimizerTest.java`:

```java
package com.company.ctx.optimizers.gradle;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GradleOptimizerTest {
    private final GradleOptimizer optimizer = new GradleOptimizer();

    @Test
    void supportsGradleType() {
        assertThat(optimizer.supports(input("", InputType.GRADLE))).isTrue();
        assertThat(optimizer.supports(input("", InputType.MAVEN))).isFalse();
    }

    @Test
    void failedBuildWithCompileErrors() {
        String output = """
                > Configure project :
                > Task :compileJava FAILED
                /app/src/main/java/com/example/UserService.java:42: error: cannot find symbol
                    return bar.doSomething();
                               ^
                Downloading https://services.gradle.org/distributions/gradle-8.5.zip
                > Task :processResources UP-TO-DATE

                FAILURE: Build failed with an exception.

                * What went wrong:
                > Compilation failed; see the compiler error output for details.

                BUILD FAILED in 3s
                """;
        var result = optimizer.optimize(input(output, InputType.GRADLE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("BUILD FAILED");
        assertThat(combined).contains(":compileJava FAILED");
        assertThat(combined).contains("UserService.java:42");
        assertThat(combined).doesNotContain("Downloading");
        assertThat(combined).doesNotContain("UP-TO-DATE");
    }

    @Test
    void successfulBuild() {
        String output = """
                > Task :compileJava
                > Task :processResources UP-TO-DATE
                > Task :classes
                > Task :jar
                BUILD SUCCESSFUL in 4s
                3 actionable tasks: 2 executed, 1 up-to-date
                """;
        var result = optimizer.optimize(input(output, InputType.GRADLE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("BUILD SUCCESSFUL");
        assertThat(combined).doesNotContain("UP-TO-DATE");
    }

    @Test
    void failedTestsIncluded() {
        String output = """
                > Task :test
                UserServiceTest > shouldCreateUser FAILED
                    java.lang.AssertionError at UserServiceTest.java:24
                UserServiceTest > shouldDeleteUser FAILED
                    java.lang.AssertionError at UserServiceTest.java:45
                5 tests completed, 2 failed
                > Task :test FAILED
                BUILD FAILED in 6s
                """;
        var result = optimizer.optimize(input(output, InputType.GRADLE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("5 tests completed, 2 failed");
        assertThat(combined).contains("UserServiceTest > shouldCreateUser FAILED");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        var result = optimizer.optimize(input("", InputType.GRADLE));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("./gradlew build", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=GradleOptimizerTest test`

Expected: compilation fails — `GradleOptimizer` does not exist.

- [ ] **Step 3: Implement GradleOptimizer**

Create `src/main/java/com/company/ctx/optimizers/gradle/GradleOptimizer.java`:

```java
package com.company.ctx.optimizers.gradle;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class GradleOptimizer implements Optimizer {

    private static final Pattern FAILED_TASK   = Pattern.compile("> Task :.+ FAILED");
    private static final Pattern TEST_RESULTS  = Pattern.compile("\\d+ tests? completed.*");
    private static final Pattern TEST_FAILED   = Pattern.compile(".+ > .+ FAILED");
    private static final Pattern COMPILE_ERROR = Pattern.compile(".+\\.java:\\d+: error:.*");
    private static final int MAX_STACK_FRAMES  = 5;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GRADLE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return result(input, output, List.of("BUILD SUCCESSFUL"), List.of());
        }

        boolean buildFailed = output.contains("BUILD FAILED");
        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        summary.add(buildFailed ? "BUILD FAILED" : "BUILD SUCCESSFUL");

        int stackFrames = 0;
        boolean inWhatWentWrong = false;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();

            if (stripped.startsWith("* What went wrong:")) { inWhatWentWrong = true; continue; }
            if (stripped.startsWith("* Try:")
                    || stripped.startsWith("* Get more help")
                    || stripped.startsWith("* Exception is:")) { inWhatWentWrong = false; }

            if (FAILED_TASK.matcher(stripped).find())      { details.add(stripped); continue; }
            if (COMPILE_ERROR.matcher(stripped).matches()) { details.add(stripped); continue; }
            if (TEST_RESULTS.matcher(stripped).matches())  { summary.add(stripped); continue; }
            if (TEST_FAILED.matcher(stripped).matches())   { details.add("  FAILED: " + stripped); continue; }

            if (inWhatWentWrong && stripped.startsWith(">")) { details.add(stripped); continue; }

            if (stripped.startsWith("at ") && stackFrames < MAX_STACK_FRAMES) {
                details.add(stripped);
                stackFrames++;
            }
        }

        return result(input, output, summary, details);
    }

    private OptimizationResult result(OptimizationInput input, String output,
                                      List<String> summary, List<String> details) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        boolean failed = summary.stream().anyMatch(l -> l.contains("FAILED"));
        return new OptimizationResult(
                name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GradleOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

In `src/main/java/com/company/ctx/cli/CtxCommand.java`, find `defaultEngine()` and add `GradleOptimizer` before `GenericOptimizer`:

```java
import com.company.ctx.optimizers.gradle.GradleOptimizer;
// ... existing imports ...

private static OptimizerEngine defaultEngine() {
    var optimizers = List.of(
            new GitStatusOptimizer(),
            new GitDiffOptimizer(),
            new MavenOptimizer(),
            new GradleOptimizer(),       // ADD THIS
            new JavaStacktraceOptimizer(),
            new LogOptimizer(),
            new GenericOptimizer()
    );
    return new OptimizerEngine(optimizers, new SecretRedactor());
}
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=GradleOptimizerTest test`

Expected: 4/4 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/gradle \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/gradle
git commit -m "feat: add GradleOptimizer"
```

---

### Task 3: TscOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/typescript/TscOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/optimizers/typescript/TscOptimizerTest.java`

**Interfaces consumed:** `InputType.TSC` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/typescript/TscOptimizerTest.java`:

```java
package com.company.ctx.optimizers.typescript;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class TscOptimizerTest {
    private final TscOptimizer optimizer = new TscOptimizer();

    @Test
    void supportsTscType() {
        assertThat(optimizer.supports(input("", InputType.TSC))).isTrue();
        assertThat(optimizer.supports(input("", InputType.JEST))).isFalse();
    }

    @Test
    void zeroErrorsReturnsSuccessMessage() {
        var result = optimizer.optimize(input("", InputType.TSC));
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(String.join("\n", result.summary())).contains("0 TypeScript errors");
    }

    @Test
    void errorsGroupedByFile() {
        String output = """
                src/components/Button.tsx(14,7): error TS2345: Argument of type 'string' is not assignable to parameter of type 'number'.
                src/components/Button.tsx(22,3): error TS2554: Expected 2 arguments, but got 1.
                src/api/client.ts(8,1): error TS2307: Cannot find module './types' or its corresponding type declarations.
                Found 3 errors in 2 files.
                """;
        var result = optimizer.optimize(input(output, InputType.TSC));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("3 errors");
        assertThat(combined).contains("2 files");
        assertThat(combined).contains("Button.tsx(14,7)");
        assertThat(combined).contains("client.ts(8,1)");
        assertThat(combined).doesNotContain("Found 3 errors");
    }

    @Test
    void moreThanThreeErrorsPerFileShowsEllipsis() {
        String output = """
                src/Foo.tsx(1,1): error TS1001: error one.
                src/Foo.tsx(2,1): error TS1002: error two.
                src/Foo.tsx(3,1): error TS1003: error three.
                src/Foo.tsx(4,1): error TS1004: error four.
                Found 4 errors in 1 file.
                """;
        var result = optimizer.optimize(input(output, InputType.TSC));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("1 more");
        // Only 3 actual error lines shown
        long errorLines = (result.summary().stream().filter(l -> l.contains("TS10")).count()
                + result.details().stream().filter(l -> l.contains("TS10")).count());
        assertThat(errorLines).isEqualTo(3);
    }

    @Test
    void longLinesAreTruncatedAt120Chars() {
        String longMessage = "A".repeat(200);
        String output = "src/Foo.tsx(1,1): error TS9999: " + longMessage + "\nFound 1 error.\n";
        var result = optimizer.optimize(input(output, InputType.TSC));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).anyMatch(s -> s.length() <= 125); // 120 + "…" + some slack
    }

    @Test
    void emptyOutputIsSuccess() {
        var result = optimizer.optimize(input("", InputType.TSC));
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("tsc --noEmit", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=TscOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement TscOptimizer**

Create `src/main/java/com/company/ctx/optimizers/typescript/TscOptimizer.java`:

```java
package com.company.ctx.optimizers.typescript;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

public final class TscOptimizer implements Optimizer {

    private static final Pattern TS_ERROR = Pattern.compile("(.+\\.tsx?)\\((\\d+),(\\d+)\\): error (TS\\d+): (.+)");
    private static final int MAX_ERRORS_PER_FILE = 3;
    private static final int MAX_LINE_LENGTH     = 120;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.TSC;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput().strip();
        if (output.isBlank() || output.startsWith("Found 0 errors")) {
            return success(input, "✓ 0 TypeScript errors");
        }

        Map<String, List<String>> byFile = new LinkedHashMap<>();
        List<String> globalErrors = new ArrayList<>();

        for (String line : output.lines().toList()) {
            if (line.startsWith("Found ") || line.isBlank()) continue;
            String truncated = line.length() > MAX_LINE_LENGTH
                    ? line.substring(0, MAX_LINE_LENGTH) + "…" : line;

            var m = TS_ERROR.matcher(line);
            if (m.find()) {
                byFile.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(truncated);
            } else if (line.startsWith("error TS")) {
                globalErrors.add(truncated);
            }
        }

        int totalErrors = byFile.values().stream().mapToInt(List::size).sum() + globalErrors.size();
        if (totalErrors == 0) return success(input, "✓ 0 TypeScript errors");

        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        summary.add("TypeScript — " + totalErrors + " error" + (totalErrors == 1 ? "" : "s")
                + (byFile.isEmpty() ? "" : " in " + byFile.size() + " file" + (byFile.size() == 1 ? "" : "s")));

        byFile.forEach((file, errors) -> {
            int shown = Math.min(errors.size(), MAX_ERRORS_PER_FILE);
            details.addAll(errors.subList(0, shown));
            if (errors.size() > MAX_ERRORS_PER_FILE)
                details.add("  … and " + (errors.size() - MAX_ERRORS_PER_FILE) + " more error(s) in " + file);
        });
        details.addAll(globalErrors);

        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(), OptimizationStatus.FAILED, summary, details, output,
                (int) output.lines().count(), summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult success(OptimizationInput input, String msg) {
        String output = input.combinedOutput();
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS, List.of(msg), List.of(), output,
                (int) output.lines().count(), 1,
                output.getBytes(StandardCharsets.UTF_8).length, msg.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "TscOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

In `CtxCommand.defaultEngine()`, add `TscOptimizer` after `GradleOptimizer`:

```java
import com.company.ctx.optimizers.typescript.TscOptimizer;
// ...
private static OptimizerEngine defaultEngine() {
    var optimizers = List.of(
            new GitStatusOptimizer(),
            new GitDiffOptimizer(),
            new MavenOptimizer(),
            new GradleOptimizer(),
            new TscOptimizer(),          // ADD THIS
            new JavaStacktraceOptimizer(),
            new LogOptimizer(),
            new GenericOptimizer()
    );
    return new OptimizerEngine(optimizers, new SecretRedactor());
}
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=TscOptimizerTest test`

Expected: 5/5 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test`

Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/typescript \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/typescript
git commit -m "feat: add TscOptimizer"
```

---

### Task 4: JestOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/javascript/JestOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/optimizers/javascript/JestOptimizerTest.java`

**Interfaces consumed:** `InputType.JEST` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/javascript/JestOptimizerTest.java`:

```java
package com.company.ctx.optimizers.javascript;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class JestOptimizerTest {
    private final JestOptimizer optimizer = new JestOptimizer();

    @Test
    void supportsJestType() {
        assertThat(optimizer.supports(input("", InputType.JEST))).isTrue();
        assertThat(optimizer.supports(input("", InputType.TSC))).isFalse();
    }

    @Test
    void allPassingShowsOnlyTotals() {
        String output = """
                 PASS  src/utils/format.test.ts
                  ✓ formats bytes correctly (5 ms)
                  ✓ handles zero (1 ms)
                Test Suites: 1 passed, 1 total
                Tests:       2 passed, 2 total
                Time:        1.234 s
                """;
        var result = optimizer.optimize(input(output, InputType.JEST));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("2 passed");
        assertThat(combined).doesNotContain("✓ formats");
    }

    @Test
    void failedTestIncludesNameAndFirstFrames() {
        String output = """
                 FAIL  src/components/Button.test.tsx
                  ✓ renders correctly (3 ms)
                  ✗ calls onClick when clicked (12 ms)

                  ● Button › calls onClick when clicked

                    Expected: true
                    Received: false

                      at Object.<anonymous> (src/components/Button.test.tsx:23:5)
                      at Promise.then.completed (node_modules/jest-circus/runner.js:276:28)
                      at node_modules/jest-circus/runner.js:180:2

                Test Suites: 1 failed, 1 total
                Tests:       1 failed, 1 passed, 2 total
                Time:        2.5 s
                """;
        var result = optimizer.optimize(input(output, InputType.JEST));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("● Button › calls onClick when clicked");
        assertThat(combined).contains("Button.test.tsx:23");
        assertThat(combined).doesNotContain("jest-circus");
        assertThat(combined).doesNotContain("✓ renders correctly");
    }

    @Test
    void coverageTableIsRemoved() {
        String output = """
                 PASS  src/utils/format.test.ts
                ----------|---------|----------|---------|---------|
                File      | % Stmts | % Branch | % Funcs | % Lines |
                ----------|---------|----------|---------|---------|
                All files |     100 |      100 |     100 |     100 |
                ----------|---------|----------|---------|---------|
                Tests:    1 passed, 1 total
                Time:     0.5 s
                """;
        var result = optimizer.optimize(input(output, InputType.JEST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("% Stmts");
        assertThat(combined).doesNotContain("-------");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.JEST))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("jest", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=JestOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement JestOptimizer**

Create `src/main/java/com/company/ctx/optimizers/javascript/JestOptimizer.java`:

```java
package com.company.ctx.optimizers.javascript;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class JestOptimizer implements Optimizer {

    private static final int MAX_STACK_FRAMES = 3;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.JEST;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return empty(input);
        }

        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        boolean inCoverage = false;
        boolean inFailure  = false;
        int     stackFrames = 0;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();

            // Coverage table: starts with ------- or header row
            if (stripped.startsWith("----------|") || stripped.startsWith("File      |")) {
                inCoverage = true;
            }
            if (inCoverage) {
                if (stripped.isBlank()) inCoverage = false;
                continue;
            }

            // Suite PASS / FAIL lines
            if (stripped.matches("(PASS|FAIL)\\s+.+")) { details.add(stripped); continue; }

            // Failure header "● Suite › test name"
            if (stripped.startsWith("●")) {
                inFailure   = true;
                stackFrames = 0;
                details.add(stripped);
                continue;
            }

            // Summary lines
            if (stripped.startsWith("Test Suites:") || stripped.startsWith("Tests:") || stripped.startsWith("Time:")) {
                summary.add(stripped);
                continue;
            }
            if (stripped.startsWith("Snapshots:")) continue;

            if (inFailure) {
                // Skip Jest-internal stack frames
                if (stripped.startsWith("at ") && stripped.contains("node_modules")) continue;
                // Keep user stack frames up to MAX
                if (stripped.startsWith("at ")) {
                    if (stackFrames < MAX_STACK_FRAMES) { details.add("  " + stripped); stackFrames++; }
                    continue;
                }
                // Skip source preview ("  > 23 |" or "       |")
                if (stripped.matches(">?\\s*\\d+\\s*\\|.*") || stripped.matches("\\^+")) continue;
                // Keep error messages and test names
                if (!stripped.isBlank() && !stripped.startsWith("✓") && !stripped.startsWith("✗")) {
                    details.add(stripped);
                }
            }
        }

        boolean failed = output.contains("\nFAIL ");
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                (int) output.lines().count(), summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult empty(OptimizationInput input) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("No jest output"), List.of(), "", 0, 1, 0, 0, List.of(), List.of(), false);
    }

    @Override
    public String name() { return "JestOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.javascript.JestOptimizer;
// ...
new TscOptimizer(),
new JestOptimizer(),          // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=JestOptimizerTest test`

Expected: 4/4 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test` — Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/javascript \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/javascript
git commit -m "feat: add JestOptimizer"
```

---

### Task 5: DockerComposeOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/docker/DockerComposeOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/optimizers/docker/DockerComposeOptimizerTest.java`

**Interfaces consumed:** `InputType.DOCKER_COMPOSE` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/docker/DockerComposeOptimizerTest.java`:

```java
package com.company.ctx.optimizers.docker;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DockerComposeOptimizerTest {
    private final DockerComposeOptimizer optimizer = new DockerComposeOptimizer();

    @Test
    void supportsDockerComposeType() {
        assertThat(optimizer.supports(input("", InputType.DOCKER_COMPOSE))).isTrue();
        assertThat(optimizer.supports(input("", InputType.GRADLE))).isFalse();
    }

    @Test
    void verboseInfoLinesRemovedStartupKept() {
        String output = """
                [+] Running 2/2
                 ✔ Container myapp-db-1   Started
                 ✔ Container myapp-api-1  Started
                myapp-api-1  | 2024-01-15 INFO  o.s.b.SpringApplication : Starting...
                myapp-api-1  | 2024-01-15 INFO  o.s.b.SpringApplication : No active profile
                myapp-api-1  | 2024-01-15 INFO  o.s.b.w.t.TomcatWebServer : Tomcat started on port 8080
                myapp-db-1   | 2024-01-15 LOG   database system is ready to accept connections
                """;
        var result = optimizer.optimize(input(output, InputType.DOCKER_COMPOSE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("Tomcat started on port 8080");
        assertThat(combined).doesNotContain("No active profile");
        assertThat(combined).doesNotContain("Starting...");
    }

    @Test
    void errorLinesAreKept() {
        String output = """
                myapp-api-1  | 2024-01-15 ERROR c.e.Service : Failed to connect to cache
                myapp-api-1  | 2024-01-15 INFO  c.e.Service : Retrying...
                myapp-api-1  | 2024-01-15 WARN  c.e.Service : Cache unavailable, using fallback
                """;
        var result = optimizer.optimize(input(output, InputType.DOCKER_COMPOSE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("Failed to connect to cache");
        assertThat(combined).contains("Cache unavailable, using fallback");
        assertThat(combined).doesNotContain("Retrying...");
    }

    @Test
    void ansiCodesAreStripped() {
        String output = "[32m[+] Running 1/1[0m\n[32m ✔ Container app  Started[0m\n";
        var result = optimizer.optimize(input(output, InputType.DOCKER_COMPOSE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("[");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.DOCKER_COMPOSE))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("docker compose up", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=DockerComposeOptimizerTest test`

Expected: compilation fails.

- [ ] **Step 3: Implement DockerComposeOptimizer**

Create `src/main/java/com/company/ctx/optimizers/docker/DockerComposeOptimizer.java`:

```java
package com.company.ctx.optimizers.docker;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class DockerComposeOptimizer implements Optimizer {

    private static final Pattern ANSI      = Pattern.compile("\\[[;\\d]*m");
    private static final Pattern ERROR_WARN = Pattern.compile("(?i)\\b(error|warn|warning|exception|fatal)\\b");
    private static final Pattern STARTUP   = Pattern.compile(
            "(?i)(started on port|tomcat started|listening on|server started|ready to accept|" +
            "application started|started in \\d|running on port)");
    private static final Pattern EXIT      = Pattern.compile("(?i)(exited with code|container.*exit)");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.DOCKER_COMPOSE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return empty(input);
        }

        List<String> kept = new ArrayList<>();

        for (String line : output.lines().toList()) {
            String clean = ANSI.matcher(line).replaceAll("").strip();
            if (clean.isBlank()) continue;

            // "[+] Running N/N" and "✔ Container ... Started"
            if (clean.startsWith("[+] Running") || clean.matches("[✔✓] Container .+")) {
                kept.add(clean); continue;
            }
            if (ERROR_WARN.matcher(clean).find()) { kept.add(clean); continue; }
            if (STARTUP.matcher(clean).find())    { kept.add(clean); continue; }
            if (EXIT.matcher(clean).find())       { kept.add(clean); continue; }
        }

        if (kept.isEmpty()) kept.add("All services started successfully");

        boolean hasError = kept.stream().anyMatch(l -> l.toLowerCase().contains("error"));
        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(),
                hasError ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                List.of("Docker: " + kept.size() + " relevant line(s)"), kept, output,
                (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult empty(OptimizationInput input) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("No docker output"), List.of(), "", 0, 1, 0, 0, List.of(), List.of(), false);
    }

    @Override
    public String name() { return "DockerComposeOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.docker.DockerComposeOptimizer;
// ...
new JestOptimizer(),
new DockerComposeOptimizer(),   // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=DockerComposeOptimizerTest test` — Expected: 4/4 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test` — Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/docker \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/docker
git commit -m "feat: add DockerComposeOptimizer"
```

---

### Task 6: NpmListOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/npm/NpmListOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/optimizers/npm/NpmListOptimizerTest.java`

**Interfaces consumed:** `InputType.NPM_LIST` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/npm/NpmListOptimizerTest.java`:

```java
package com.company.ctx.optimizers.npm;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class NpmListOptimizerTest {
    private final NpmListOptimizer optimizer = new NpmListOptimizer();

    @Test
    void supportsNpmListType() {
        assertThat(optimizer.supports(input("", InputType.NPM_LIST))).isTrue();
        assertThat(optimizer.supports(input("", InputType.JEST))).isFalse();
    }

    @Test
    void transitiveDependenciesRemoved() {
        String output = """
                my-app@1.0.0
                ├── react@18.2.0
                │   ├── loose-envify@1.4.0
                │   │   └── js-tokens@4.0.0
                │   └── scheduler@0.23.0
                └── typescript@5.3.3
                """;
        var result = optimizer.optimize(input(output, InputType.NPM_LIST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("react@18.2.0");
        assertThat(combined).contains("typescript@5.3.3");
        assertThat(combined).doesNotContain("loose-envify");
        assertThat(combined).doesNotContain("js-tokens");
        assertThat(combined).doesNotContain("scheduler");
    }

    @Test
    void vulnerabilityWarningsKept() {
        String output = """
                my-app@1.0.0
                └── lodash@4.17.20
                npm warn EBADENGINE Unsupported engine
                npm warn found 1 high severity vulnerability
                npm fund  -- run npm fund for details
                """;
        var result = optimizer.optimize(input(output, InputType.NPM_LIST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("high severity vulnerability");
        assertThat(combined).doesNotContain("npm fund");
    }

    @Test
    void summaryLineAdded() {
        String output = """
                my-app@1.0.0
                ├── react@18.2.0
                │   └── scheduler@0.23.0
                └── typescript@5.3.3
                """;
        var result = optimizer.optimize(input(output, InputType.NPM_LIST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("2 top-level packages");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.NPM_LIST))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("npm list", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=NpmListOptimizerTest test` — Expected: compilation fails.

- [ ] **Step 3: Implement NpmListOptimizer**

Create `src/main/java/com/company/ctx/optimizers/npm/NpmListOptimizer.java`:

```java
package com.company.ctx.optimizers.npm;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class NpmListOptimizer implements Optimizer {

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.NPM_LIST;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return empty(input);
        }

        List<String> kept    = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        AtomicInteger topLevel = new AtomicInteger(0);
        AtomicInteger total    = new AtomicInteger(0);

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;

            // Root package line (no tree chars, no npm prefix)
            if (!stripped.startsWith("├") && !stripped.startsWith("└") &&
                !stripped.startsWith("│") && !stripped.startsWith("npm") &&
                !stripped.startsWith("|")) {
                kept.add(stripped);
                continue;
            }
            // Count total packages (all tree entries)
            if (stripped.startsWith("├") || stripped.startsWith("└") || stripped.startsWith("│")) {
                total.incrementAndGet();
            }
            // Top-level dependency: line starts with tree char AND the raw line has no leading whitespace
            if ((stripped.startsWith("├──") || stripped.startsWith("└──")) && !line.startsWith(" ") && !line.startsWith("\t") && !line.startsWith("│")) {
                kept.add(stripped);
                topLevel.incrementAndGet();
                continue;
            }
            // npm warn/error (skip fund notices)
            if (stripped.startsWith("npm warn") || stripped.startsWith("npm error") || stripped.startsWith("npm ERR")) {
                if (!stripped.contains("fund")) {
                    warnings.add(stripped);
                }
            }
        }

        kept.addAll(warnings);
        kept.add(topLevel.get() + " top-level packages (" + total.get() + " total)");

        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(kept.get(kept.size() - 1)),
                kept.subList(0, kept.size() - 1),
                output, (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult empty(OptimizationInput input) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("0 top-level packages (0 total)"), List.of(), "", 0, 1, 0, 0,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "NpmListOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.npm.NpmListOptimizer;
// ...
new DockerComposeOptimizer(),
new NpmListOptimizer(),         // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=NpmListOptimizerTest test` — Expected: 4/4 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test` — Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/npm \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/npm
git commit -m "feat: add NpmListOptimizer"
```

---

### Task 7: LsOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/filesystem/LsOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/optimizers/filesystem/LsOptimizerTest.java`

**Interfaces consumed:** `InputType.LS` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/filesystem/LsOptimizerTest.java`:

```java
package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class LsOptimizerTest {
    private final LsOptimizer optimizer = new LsOptimizer();

    @Test
    void supportsLsType() {
        assertThat(optimizer.supports(input("", InputType.LS))).isTrue();
        assertThat(optimizer.supports(input("", InputType.GREP))).isFalse();
    }

    @Test
    void shortOutputPassesThroughUnchanged() {
        String output = "file1.java\nfile2.java\nfile3.java\n";
        var result = optimizer.optimize(input(output, InputType.LS));

        assertThat(result.optimizedLines()).isEqualTo(result.originalLines());
    }

    @Test
    void longFormatRemovesPermissionsOwnerGroup() {
        String output = """
                total 48
                drwxr-xr-x  8 isaac staff  256 Jan 15 10:30 src
                -rw-r--r--  1 isaac staff  892 Jan 15 10:25 pom.xml
                -rw-r--r--  1 isaac staff 2048 Jan 15 10:20 README.md
                -rw-r--r--  1 isaac staff  128 Jan 14 09:00 .gitignore
                drwxr-xr-x  3 isaac staff   96 Jan 13 14:00 target
                -rw-r--r--  1 isaac staff  512 Jan 12 08:00 config.yaml
                -rw-r--r--  1 isaac staff  256 Jan 11 07:00 build.gradle
                -rw-r--r--  1 isaac staff  111 Jan 10 06:00 settings.gradle
                drwxr-xr-x  2 isaac staff   64 Jan 09 05:00 docs
                -rw-r--r--  1 isaac staff  444 Jan 08 04:00 docker-compose.yml
                -rw-r--r--  1 isaac staff  333 Jan 07 03:00 Dockerfile
                -rw-r--r--  1 isaac staff  222 Jan 06 02:00 .env.example
                -rw-r--r--  1 isaac staff  111 Jan 05 01:00 .editorconfig
                -rw-r--r--  1 isaac staff  100 Jan 04 00:00 .eslintrc.js
                -rw-r--r--  1 isaac staff   99 Jan 03 23:00 .prettierrc
                -rw-r--r--  1 isaac staff   88 Jan 02 22:00 tsconfig.json
                -rw-r--r--  1 isaac staff   77 Jan 01 21:00 package.json
                -rw-r--r--  1 isaac staff   66 Dec 31 20:00 package-lock.json
                -rw-r--r--  1 isaac staff   55 Dec 30 19:00 jest.config.js
                -rw-r--r--  1 isaac staff   44 Dec 29 18:00 babel.config.js
                -rw-r--r--  1 isaac staff   33 Dec 28 17:00 webpack.config.js
                """;
        var result = optimizer.optimize(input(output, InputType.LS));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("pom.xml");
        assertThat(combined).contains("src");
        assertThat(combined).doesNotContain("drwxr-xr-x");
        assertThat(combined).doesNotContain("isaac");
        assertThat(combined).doesNotContain("staff");
        assertThat(combined).doesNotContain("total 48");
        // Summary counts dirs and files
        assertThat(combined).contains("dir");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.LS))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("ls -la", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=LsOptimizerTest test` — Expected: compilation fails.

- [ ] **Step 3: Implement LsOptimizer**

Create `src/main/java/com/company/ctx/optimizers/filesystem/LsOptimizer.java`:

```java
package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LsOptimizer implements Optimizer {

    private static final int PASS_THROUGH_THRESHOLD = 20;
    // Matches: permissions links owner group size date name
    private static final Pattern LONG_LINE = Pattern.compile(
            "^[dlrwx\\-]{10}\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+(\\w+\\s+\\d+\\s+[\\d:]+)\\s+(.+)$");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.LS;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();

        if (lines.size() <= PASS_THROUGH_THRESHOLD) {
            return passThrough(input, output, lines.size());
        }

        // Detect long format
        boolean longFormat = lines.stream().anyMatch(l -> LONG_LINE.matcher(l).matches());

        if (longFormat) {
            return optimizeLongFormat(input, output, lines);
        }

        // Plain ls — keep all, add count
        List<String> kept = new ArrayList<>(lines);
        kept.add("(" + lines.size() + " entries)");
        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("(" + lines.size() + " entries)"),
                lines, output, lines.size(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult optimizeLongFormat(OptimizationInput input, String output, List<String> lines) {
        List<String> dirs  = new ArrayList<>();
        List<String> files = new ArrayList<>();

        for (String line : lines) {
            if (line.startsWith("total")) continue;
            Matcher m = LONG_LINE.matcher(line);
            if (!m.matches()) continue;
            String size = m.group(1);
            String date = m.group(2);
            String name = m.group(3);
            if (name.equals(".") || name.equals("..")) continue;
            String formatted = String.format("%6s  %s  %s", size, date, name);
            if (line.startsWith("d")) dirs.add(formatted);
            else files.add(formatted);
        }

        List<String> kept = new ArrayList<>();
        kept.addAll(dirs);
        kept.addAll(files);
        String summary = dirs.size() + " dir(s), " + files.size() + " file(s)";
        kept.add(summary);

        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(summary), kept.subList(0, kept.size() - 1), output,
                (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult passThrough(OptimizationInput input, String output, int lines) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(), List.of(output), output, lines, lines,
                output.getBytes(StandardCharsets.UTF_8).length,
                output.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "LsOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.filesystem.LsOptimizer;
// ...
new NpmListOptimizer(),
new LsOptimizer(),              // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=LsOptimizerTest test` — Expected: 3/3 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test` — Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/filesystem \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/filesystem
git commit -m "feat: add LsOptimizer"
```

---

### Task 8: GrepOptimizer

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/search/GrepOptimizer.java`
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Test: `src/test/java/com/company/ctx/optimizers/search/GrepOptimizerTest.java`

**Interfaces consumed:** `InputType.GREP` (Task 1)

- [ ] **Step 1: Write failing tests**

Create `src/test/java/com/company/ctx/optimizers/search/GrepOptimizerTest.java`:

```java
package com.company.ctx.optimizers.search;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GrepOptimizerTest {
    private final GrepOptimizer optimizer = new GrepOptimizer();

    @Test
    void supportsGrepType() {
        assertThat(optimizer.supports(input("", InputType.GREP))).isTrue();
        assertThat(optimizer.supports(input("", InputType.LS))).isFalse();
    }

    @Test
    void matchLinesKeptWithSummary() {
        String output = """
                src/api/client.ts:8:import { ApiResponse } from './types';
                src/utils/format.ts:3:export function format(value: any): string {
                """;
        var result = optimizer.optimize(input(output, InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("src/api/client.ts:8");
        assertThat(combined).contains("src/utils/format.ts:3");
        assertThat(combined).contains("2 match");
    }

    @Test
    void noMatchesReturnsMessage() {
        var result = optimizer.optimize(input("", InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).containsIgnoringCase("no matches");
    }

    @Test
    void ansiCodesStripped() {
        String output = "[35msrc/Foo.ts[0m:[32m10[0m:const x = 1;\n";
        var result = optimizer.optimize(input(output, InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("[");
        assertThat(combined).contains("src/Foo.ts");
    }

    @Test
    void separatorLinesRemoved() {
        String output = """
                src/Foo.ts:1:first match
                --
                src/Bar.ts:5:second match
                --
                """;
        var result = optimizer.optimize(input(output, InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("--");
        assertThat(combined).contains("src/Foo.ts:1");
        assertThat(combined).contains("src/Bar.ts:5");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.GREP))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("rg \"import\"", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
```

- [ ] **Step 2: Verify red state**

Run: `mvn -B -Dtest=GrepOptimizerTest test` — Expected: compilation fails.

- [ ] **Step 3: Implement GrepOptimizer**

Create `src/main/java/com/company/ctx/optimizers/search/GrepOptimizer.java`:

```java
package com.company.ctx.optimizers.search;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

public final class GrepOptimizer implements Optimizer {

    private static final Pattern ANSI       = Pattern.compile("\\[[;\\d]*m");
    private static final Pattern MATCH_LINE = Pattern.compile("^([^:]+):(\\d+):(.+)$");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GREP;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return noMatches(input);
        }

        List<String> kept = new ArrayList<>();
        Map<String, Integer> matchesPerFile = new LinkedHashMap<>();

        for (String line : output.lines().toList()) {
            String clean = ANSI.matcher(line).replaceAll("").strip();
            if (clean.isBlank() || clean.equals("--")) continue;
            // Skip rg summary lines ("N matches in M files")
            if (clean.matches("\\d+ match.*in \\d+ file.*")) continue;

            kept.add(clean);
            Matcher m = MATCH_LINE.matcher(clean);
            if (m.matches()) {
                matchesPerFile.merge(m.group(1), 1, Integer::sum);
            }
        }

        if (kept.isEmpty()) return noMatches(input);

        int total = matchesPerFile.values().stream().mapToInt(Integer::intValue).sum();
        String summary = total + " match" + (total == 1 ? "" : "es") +
                " in " + matchesPerFile.size() + " file" + (matchesPerFile.size() == 1 ? "" : "s");
        kept.add(summary);

        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(summary), kept.subList(0, kept.size() - 1), output,
                (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult noMatches(OptimizationInput input) {
        String output = input.combinedOutput();
        String msg    = "No matches found";
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(msg), List.of(), output,
                (int) output.lines().count(), 1,
                output.getBytes(StandardCharsets.UTF_8).length,
                msg.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GrepOptimizer"; }
}
```

- [ ] **Step 4: Register in defaultEngine()**

```java
import com.company.ctx.optimizers.search.GrepOptimizer;
// ...
new LsOptimizer(),
new GrepOptimizer(),            // ADD THIS
new JavaStacktraceOptimizer(),
```

- [ ] **Step 5: Run tests**

Run: `mvn -B -Dtest=GrepOptimizerTest test` — Expected: 5/5 pass.

- [ ] **Step 6: Run full suite**

Run: `mvn -B test` — Expected: BUILD SUCCESS, all tests pass.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/company/ctx/optimizers/search \
        src/main/java/com/company/ctx/cli/CtxCommand.java \
        src/test/java/com/company/ctx/optimizers/search
git commit -m "feat: add GrepOptimizer"
```
