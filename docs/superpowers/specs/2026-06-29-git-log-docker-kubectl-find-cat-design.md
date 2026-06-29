# GitLog, GitOperation, Docker, Kubectl, Find, Cat Optimizers — Design

**Date:** 2026-06-29
**Scope:** 6 new specialized optimizers.

## Goal

Cover the remaining high-priority CLI commands: git log, git operations (commit/push/pull), docker ps/images, kubectl, find, and cat.

## Architecture

Same pattern as existing optimizers:
1. Add 6 new `InputType` values
2. Extend `InputDetector.detect()` with new command-prefix cases
3. Create 6 optimizer classes in their own packages
4. Register in `CtxCommand.defaultEngine()` before `GenericOptimizer`

### Package Structure

```
src/main/java/com/company/ctx/optimizers/
├── git/GitLogOptimizer.java           (new)
├── git/GitOperationOptimizer.java     (new)
├── docker/DockerOptimizer.java        (new)
├── kubectl/KubectlOptimizer.java      (new)
├── filesystem/FindOptimizer.java      (new)
└── filesystem/CatOptimizer.java       (new)
```

### Detection (InputDetector additions, after `git diff` block)

```java
if (cmd.startsWith("git log"))    return InputType.GIT_LOG;
if (cmd.startsWith("git "))       return InputType.GIT_OPERATION;
if (cmd.startsWith("docker ps") || cmd.startsWith("docker images")
        || cmd.startsWith("docker image")) return InputType.DOCKER;
if (cmd.startsWith("kubectl"))    return InputType.KUBECTL;
if (cmd.equals("find") || cmd.startsWith("find ")) return InputType.FIND;
if (cmd.equals("cat")  || cmd.startsWith("cat "))  return InputType.CAT;
```

`git log` must be checked before the `git ` catch-all.

## Optimizer Specifications

### GitLogOptimizer

**Detects:** `InputType.GIT_LOG`

**Input format (default `git log`):**
```
commit abc1234567890abcdef1234567890abcdef123456
Author: Isaac Aranda <i@example.com>
Date:   Mon Jun 29 10:00:00 2026 -0400

    feat: add LogOptimizer JSON support

commit def567...
```

**Also handles:** `git log --oneline` (already 1 line per commit, just add summary), `git log --stat`, `git log --graph` (strip graph chars, keep commit lines).

**Output:** one line per commit:
```
abc1234  2026-06-29  Isaac Aranda  feat: add LogOptimizer JSON support
def5678  2026-06-28  Isaac Aranda  fix: mysql detection false positive
```

**Keeps:**
- Short hash (7 chars from `commit ` line)
- Date: `YYYY-MM-DD` parsed from `Date:` line
- Author name (from `Author:` line, before `<`)
- Subject line (first non-blank line after blank line after Date)

**Removes:** full hash, email, time/timezone, blank lines between commits, body paragraphs after subject

**Limits:** max 50 commits → `[... N more commits]`

**Summary:** `N commits | FIRST_DATE → LAST_DATE`

**Status:** always `SUCCESS`

---

### GitOperationOptimizer

**Detects:** `InputType.GIT_OPERATION`

**Covers:** `git commit`, `git push`, `git pull`, `git fetch`, `git merge`, `git rebase`, `git checkout`, `git switch`, `git stash`, `git tag`, `git cherry-pick`, and any other `git *` command.

**Output format by operation:**

| Operation | Output |
|-----------|--------|
| `git commit` | `ok commit: <subject> (<sha>) \| <N> files +<add> -<del>` |
| `git push` | `ok push: <branch> → <remote> (<old>..<new>)` or `ok push: up to date` |
| `git pull` | `ok pull: +<N> commits from <remote>/<branch>` or `ok pull: already up to date` |
| `git fetch` | `ok fetch: <remote> (+N refs updated)` or `ok fetch: up to date` |
| `git merge` | `ok merge: <branch> → <current>` |
| `git rebase` | `ok rebase: <N> commits onto <base>` |
| `git checkout`/`switch` | `ok checkout: <branch>` |
| `git stash` | `ok stash: <N> files stashed` |
| unknown | first meaningful line of output |

**FAILED if output contains:** `CONFLICT`, `rejected`, `error:`, `fatal:`, `failed`

**Pass-through messages:** `nothing to commit`, `already up to date`, `Everything up-to-date` → keep as-is (these are already minimal)

---

### DockerOptimizer

**Detects:** `InputType.DOCKER`

#### `docker ps` / `docker ps -a`

Input columns: `CONTAINER ID`, `IMAGE`, `COMMAND`, `CREATED`, `STATUS`, `PORTS`, `NAMES`

**Output:**
```
a1b2c3d4  nginx:latest   Up 2h    :80->80/tcp   web-server
b2c3d4e5  postgres:15    Up 3d    :5432/tcp     db
c3d4e5f6  redis:7        Exited   —             cache
```

**Keeps:** short container ID (12 chars), image name without digest, compacted status (Up Xh/Xd/Xm), ports (strip `0.0.0.0:` prefix), names
**Removes:** COMMAND column, full IMAGE digest, CREATED column, verbose port format
**Summary:** `N containers (M running, K stopped)`
**FAILED if any** status contains `Exited (1)`, `(2)`, `OOMKilled`, `Restarting`

#### `docker images` / `docker image ls`

Input columns: `REPOSITORY`, `TAG`, `IMAGE ID`, `CREATED`, `SIZE`

**Output:**
```
nginx:latest    142MB
postgres:15     379MB
redis:7         130MB
```

**Keeps:** `REPOSITORY:TAG`, `SIZE`
**Removes:** IMAGE ID, CREATED
**Summary:** `N images, X.X GB total` (parse SIZE, sum)

---

### KubectlOptimizer

**Detects:** `InputType.KUBECTL`

**Subcommand routing:** inspect second token of command.

#### `kubectl get pods` / `kubectl get pod`
Keep table as-is (already compact). Add summary: `N/M pods ready`.
FAILED if STATUS column contains `CrashLoopBackOff`, `Error`, `OOMKilled`, `ImagePullBackOff`, `ErrImagePull`.

#### `kubectl get nodes`
Keep: NAME, STATUS, ROLES, AGE, VERSION. Summary: `N nodes (M Ready)`.

#### `kubectl get services` / `kubectl get svc`
Keep: NAME, TYPE, CLUSTER-IP, EXTERNAL-IP, PORT(S). Summary: `N services`.

#### `kubectl get deployments` / `kubectl get deploy`
Keep: NAME, READY, UP-TO-DATE, AVAILABLE. Summary: `N deployments (M available)`.
FAILED if AVAILABLE < READY for any deployment.

#### `kubectl get all`
Group output by resource type. For each type: summary line `TYPE: N items`.

#### `kubectl logs`
Apply LogOptimizer logic: last 100 lines, deduplicate repeated lines, always keep ERROR/WARN/FATAL.

#### `kubectl describe`
Keep only: `Status:` section, `Events:` section (last 10 events).
Strip: Labels, Annotations, static spec/selector details.

#### Unknown subcommands
Pass through with line-count summary and `SUCCESS`.

---

### FindOptimizer

**Detects:** `InputType.FIND`

**< 20 results:** list individually, no grouping.

**≥ 20 results:** group by parent directory:
```
src/main/java/com/company/ctx/core/          5 files
src/main/java/com/company/ctx/optimizers/   12 files
src/test/java/                               8 files
[... 3 more directories, 22 more files]
Total: 47 files
```

**Limits:** show at most 30 directory groups; if more, add `[... N more directories, M more files]`.

**Summary:** `Total: N files`

**FAILED if output contains:** `Permission denied`, `No such file or directory`

---

### CatOptimizer

**Detects:** `InputType.CAT`

**< 50 lines:** pass through unchanged. Summary: `N lines, X KB`.

**≥ 50 lines:** head + tail truncation:
```
[first 30 lines of content]
[... 420 lines omitted ...]
[last 10 lines of content]
```

**JSON detection:** if first non-blank line is `{` or `[`, pretty-format and truncate at 50 lines.

**Binary detection:** if content contains null bytes or >10% non-printable chars → `[binary file, N bytes]`.

**Summary:** `N lines, X KB`

**Status:** always `SUCCESS`

---

## Testing

One test class per optimizer. Mandatory tests:

| Optimizer | Required test cases |
|-----------|---------------------|
| GitLog | verbose → 1-line-per-commit; oneline passthrough; max 50 commits; summary with date range |
| GitOperation | commit → ok line; push → ok line; CONFLICT → FAILED; "nothing to commit" passthrough; pull with N commits |
| Docker | ps compact output; ps FAILED on bad exit; images compact; images size sum in summary |
| Kubectl | get pods summary + FAILED on CrashLoopBackOff; logs dedup; describe strips labels; get all groups by type |
| Find | <20 individual list; ≥20 grouped by dir; "Permission denied" → FAILED |
| Cat | <50 passthrough; ≥50 head+tail; JSON detection; binary detection |

**Compression+signal test (mandatory for each):** one test asserting `outputLines < inputLines / K` AND key signals present.

**InputDetectorTest additions:**
- `git log --oneline` → `GIT_LOG`
- `git commit -m "msg"` → `GIT_OPERATION`
- `git push origin main` → `GIT_OPERATION`
- `docker ps -a` → `DOCKER`
- `docker images` → `DOCKER`
- `kubectl get pods` → `KUBECTL`
- `kubectl logs my-pod` → `KUBECTL`
- `find . -name "*.java"` → `FIND`
- `cat application.log` → `CAT`
- `cat pom.xml` → `CAT`

## Global Constraints

- All optimizers implement `Optimizer` interface unchanged
- `optimize()` never throws — bad/empty input returns valid `OptimizationResult` with `SUCCESS`
- `supports()` checks `input.inputType() == InputType.X` only
- `catch(Throwable)` not `catch(Exception)` at hook/metrics boundaries
- No optimizer stores command text, file paths, secrets, or user content in metrics
- `GenericOptimizer` remains last-resort fallback
- No changes to existing optimizer behavior or tests
