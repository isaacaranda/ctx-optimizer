# Balanced Git Diff Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace count-only Git diff output with bounded, reviewable hunk excerpts and accurate metric wording.

**Architecture:** `GitDiffOptimizer` parses files and hunks into focused internal records, then renders bounded excerpts into `details`. `TextRenderer` distinguishes semantic optimized lines from final presentation lines.

**Tech Stack:** Java 21, JUnit 5, AssertJ

## Global Constraints

- Keep every changed filename and hunk header.
- Keep at most 16 body lines per hunk, 80 detail lines per file, and 320 globally.
- Omit generated lockfile bodies.
- Mark every omission and set `truncated=true`.

---

### Task 1: Balanced diff excerpts

**Files:**
- Modify: `src/main/java/com/company/ctx/optimizers/git/GitDiffOptimizer.java`
- Modify: `src/test/java/com/company/ctx/optimizers/git/GitDiffOptimizerTest.java`

**Interfaces:**
- Consumes and produces the existing `Optimizer` contract.

- [ ] Add failing tests for hunk preservation, head/tail truncation, lockfile omission, caps, and secret findings.
- [ ] Run `mvn -B -Dtest=GitDiffOptimizerTest test` and confirm count-only behavior fails expectations.
- [ ] Implement file/hunk parsing and bounded rendering.
- [ ] Run the focused tests to green.

### Task 2: Metric clarity and real-diff validation

**Files:**
- Modify: `src/main/java/com/company/ctx/core/TextRenderer.java`
- Modify: `src/test/java/com/company/ctx/core/RendererTest.java`
- Modify: `README.md`

**Interfaces:**
- Text output labels internal optimized counts as `Optimized content lines`.

- [ ] Add a failing renderer assertion for unambiguous metric wording.
- [ ] Update renderer and README documentation.
- [ ] Run the complete suite and package the universal JAR.
- [ ] Optimize the supplied `raw.txt` and verify filenames, hunks, byte reduction, and truncation markers.
