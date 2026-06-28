# ctx-optimizer MVP Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a Java 21 Maven CLI that optimizes noisy developer command output for AI-agent context.

**Architecture:** The CLI uses Picocli to route commands into a small core engine. The engine redacts secrets, detects input type, selects a deterministic optimizer, applies output limits, and renders text or JSON.

**Tech Stack:** Java 21, Maven, Picocli, Jackson, JUnit 5, AssertJ.

## Global Constraints

- The first version must be deterministic and rule-based.
- No LLM calls are allowed.
- Dangerous commands must not execute.
- Secrets must be redacted before and after optimization.
- Every optimized response must provide a raw-output hint unless `--raw` is used.
- Tests must be written before production behavior.

---

### Task 1: Project Skeleton and Core Model

**Files:**
- Create: `pom.xml`
- Create: `src/main/java/com/company/ctx/Main.java`
- Create: `src/main/java/com/company/ctx/core/InputType.java`
- Create: `src/main/java/com/company/ctx/core/Severity.java`
- Create: `src/main/java/com/company/ctx/core/OptimizationStatus.java`
- Create: `src/main/java/com/company/ctx/core/Finding.java`
- Create: `src/main/java/com/company/ctx/core/OptimizationInput.java`
- Create: `src/main/java/com/company/ctx/core/OptimizationResult.java`
- Test: `src/test/java/com/company/ctx/core/OptimizationResultTest.java`

**Interfaces:**
- Produces: immutable core records used by every optimizer and renderer.

- [ ] Write failing tests for reduction percentage and line counting.
- [ ] Run `mvn test -Dtest=OptimizationResultTest` and confirm failure.
- [ ] Add Maven config and core records.
- [ ] Run `mvn test -Dtest=OptimizationResultTest` and confirm pass.

### Task 2: Redaction and Command Policy

**Files:**
- Create: `src/main/java/com/company/ctx/security/SecretRedactor.java`
- Create: `src/main/java/com/company/ctx/security/CommandDecision.java`
- Create: `src/main/java/com/company/ctx/security/CommandPolicy.java`
- Test: `src/test/java/com/company/ctx/security/SecretRedactorTest.java`
- Test: `src/test/java/com/company/ctx/security/CommandPolicyTest.java`

**Interfaces:**
- Produces: `SecretRedactor.redact(String)` and `CommandPolicy.evaluate(List<String>)`.

- [ ] Write failing tests for password, bearer token, JDBC credential, allowed git status, and blocked rm.
- [ ] Run targeted tests and confirm failure.
- [ ] Implement redaction and policy.
- [ ] Run targeted tests and confirm pass.

### Task 3: Optimizer Engine and Renderers

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/Optimizer.java`
- Create: `src/main/java/com/company/ctx/core/InputDetector.java`
- Create: `src/main/java/com/company/ctx/core/OptimizerEngine.java`
- Create: `src/main/java/com/company/ctx/core/TextRenderer.java`
- Create: `src/main/java/com/company/ctx/core/JsonRenderer.java`
- Test: `src/test/java/com/company/ctx/core/OptimizerEngineTest.java`
- Test: `src/test/java/com/company/ctx/core/RendererTest.java`

**Interfaces:**
- Consumes: core records and `SecretRedactor`.
- Produces: `OptimizerEngine.optimize(OptimizationInput)` and renderers.

- [ ] Write failing tests proving secrets are redacted, fallback optimizer is selected, text has raw hint, and JSON is valid.
- [ ] Run targeted tests and confirm failure.
- [ ] Implement detector, engine, fallback optimizer, and renderers.
- [ ] Run targeted tests and confirm pass.

### Task 4: MVP Optimizers

**Files:**
- Create: `src/main/java/com/company/ctx/optimizers/generic/GenericOptimizer.java`
- Create: `src/main/java/com/company/ctx/optimizers/git/GitStatusOptimizer.java`
- Create: `src/main/java/com/company/ctx/optimizers/git/GitDiffOptimizer.java`
- Create: `src/main/java/com/company/ctx/optimizers/maven/MavenOptimizer.java`
- Create: `src/main/java/com/company/ctx/optimizers/logs/LogOptimizer.java`
- Create: `src/main/java/com/company/ctx/optimizers/logs/JavaStacktraceOptimizer.java`
- Test: optimizer tests under `src/test/java/com/company/ctx/optimizers`.
- Test fixtures under `src/test/resources/fixtures`.

**Interfaces:**
- Consumes: `Optimizer`.
- Produces: deterministic summaries for Git, Maven, logs, stacktraces, and generic text.

- [ ] Write failing optimizer tests using fixtures.
- [ ] Run optimizer tests and confirm failure.
- [ ] Implement each optimizer with focused parsing rules.
- [ ] Run optimizer tests and confirm pass.

### Task 5: CLI Commands

**Files:**
- Create: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Create: `src/main/java/com/company/ctx/cli/RunCommand.java`
- Create: `src/main/java/com/company/ctx/cli/FileCommand.java`
- Create: `src/main/java/com/company/ctx/cli/OptimizeCommand.java`
- Create: `src/main/java/com/company/ctx/cli/VersionCommand.java`
- Create: `src/main/java/com/company/ctx/cli/ConfigCommand.java`
- Test: `src/test/java/com/company/ctx/cli/CliCommandTest.java`

**Interfaces:**
- Consumes: `OptimizerEngine`, renderers, policy, and redactor.
- Produces: working `ctx` CLI behavior through `Main`.

- [ ] Write failing CLI tests for `version`, stdin optimize, blocked command, and JSON mode.
- [ ] Run CLI tests and confirm failure.
- [ ] Implement Picocli commands.
- [ ] Run CLI tests and confirm pass.

### Task 6: Final Verification and Documentation

**Files:**
- Create: `README.md`
- Verify: all source and test files.

**Interfaces:**
- Produces: local usage instructions and final test evidence.

- [ ] Write README with install, commands, flags, and examples.
- [ ] Run `mvn test`.
- [ ] Run a packaged CLI smoke test.
- [ ] Confirm all acceptance criteria from the design are covered.
