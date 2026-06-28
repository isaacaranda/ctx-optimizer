# Claude Code Hooks Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Claude Code hook commands that enforce command policy and replace successful Bash output with optimized context.

**Architecture:** A focused `ClaudeHookAdapter` translates Claude hook JSON to the existing policy and optimizer APIs. Picocli exposes the adapter through nested `claude-hook pre` and `claude-hook post` commands.

**Tech Stack:** Java 21, Jackson 2.17.1, Picocli 4.7.6, JUnit 5, AssertJ

## Global Constraints

- Hook input is read from stdin and protocol JSON is the only stdout output.
- Replacements must preserve Claude Code's Bash output object shape.
- Existing optimizer and command-policy behavior remains authoritative.

---

### Task 1: Hook protocol adapter

**Files:**
- Create: `src/main/java/com/company/ctx/claude/ClaudeHookAdapter.java`
- Test: `src/test/java/com/company/ctx/claude/ClaudeHookAdapterTest.java`

**Interfaces:**
- Consumes: `CommandPolicy`, `OptimizerEngine`, `InputDetector`, and Jackson `ObjectMapper`.
- Produces: `String processPre(String json)` and `String processPost(String json)`.

- [ ] Write failing tests for allow, ask, deny, optimized replacement, secret redaction, and invalid JSON.
- [ ] Run `mvn -Dtest=ClaudeHookAdapterTest test` and confirm failure because the adapter is absent.
- [ ] Implement the minimal JSON translation and validation.
- [ ] Run `mvn -Dtest=ClaudeHookAdapterTest test` and confirm all adapter tests pass.

### Task 2: CLI wiring and documentation

**Files:**
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Modify: `src/test/java/com/company/ctx/cli/CliCommandTest.java`
- Modify: `README.md`

**Interfaces:**
- Consumes: `ClaudeHookAdapter.processPre` and `processPost`.
- Produces: `ctx claude-hook pre` and `ctx claude-hook post`.

- [ ] Write failing CLI tests that pipe representative Claude hook events through both commands.
- [ ] Run `mvn -Dtest=CliCommandTest test` and confirm the new commands are missing.
- [ ] Add Picocli commands and document `.claude/settings.json` setup for Windows.
- [ ] Run `mvn test` and confirm the entire suite passes.
- [ ] Run `mvn clean package` and smoke-test both hook modes through the executable JAR.
