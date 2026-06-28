# Universal JAR Installer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add cross-platform global installation, uninstallation, and diagnostics for the universal Java 21 JAR.

**Architecture:** `PlatformPaths` resolves OS-specific storage without filesystem side effects. `ClaudeGlobalInstaller` owns copying, JSON merge/removal, backups, and diagnostics; Picocli only translates commands and renders results.

**Tech Stack:** Java 21, Jackson 2.17.1, Picocli 4.7.6, JUnit 5, AssertJ

## Global Constraints

- One universal JAR with Java 21 as the only runtime requirement.
- Existing Claude settings and unrelated hooks must be preserved.
- Installation and uninstallation must be idempotent.
- Tests must use temporary paths and never mutate the real home directory.

---

### Task 1: Platform paths

**Files:**
- Create: `src/main/java/com/company/ctx/install/PlatformPaths.java`
- Test: `src/test/java/com/company/ctx/install/PlatformPathsTest.java`

**Interfaces:**
- Produces: `PlatformPaths.resolve(String osName, Path home, Map<String,String> environment)` with `installDirectory()`, `installedJar()`, and `claudeSettings()`.

- [ ] Write tests for Windows `LOCALAPPDATA`, Linux `XDG_DATA_HOME` and fallback, and macOS Application Support.
- [ ] Run `mvn -B -Dtest=PlatformPathsTest test` and confirm missing production type failure.
- [ ] Implement pure path resolution and rerun the tests to green.

### Task 2: Installer lifecycle

**Files:**
- Create: `src/main/java/com/company/ctx/install/ClaudeGlobalInstaller.java`
- Create: `src/main/java/com/company/ctx/install/DoctorReport.java`
- Test: `src/test/java/com/company/ctx/install/ClaudeGlobalInstallerTest.java`

**Interfaces:**
- Consumes: source JAR, `PlatformPaths`, and `ObjectMapper`.
- Produces: `install()`, `uninstall()`, and `doctor()`.

- [ ] Write tests proving copy, backup, preservation, both hook registrations, idempotency, selective uninstall, and diagnostics.
- [ ] Run the focused test and confirm failure because lifecycle types are absent.
- [ ] Implement atomic JSON mutation and managed-handler detection.
- [ ] Run focused tests to green.

### Task 3: CLI and artifact

**Files:**
- Modify: `src/main/java/com/company/ctx/cli/CtxCommand.java`
- Modify: `src/test/java/com/company/ctx/cli/CliCommandTest.java`
- Modify: `pom.xml`
- Modify: `README.md`
- Delete: `.claude/settings.json`

**Interfaces:**
- Produces: `install claude --global`, `uninstall claude --global`, `doctor`, and `target/ctx-optimizer.jar`.

- [ ] Write failing CLI tests for command registration and result rendering.
- [ ] Wire commands to `ClaudeGlobalInstaller`, use a stable shaded artifact name, and document usage.
- [ ] Run all tests and package from a clean build.
- [ ] Smoke-test install, doctor, hook execution, reinstall, and uninstall with a temporary user profile.
