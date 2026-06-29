# Curl, GitHub CLI, ESLint y Database Optimizers — Design

**Date:** 2026-06-28
**Scope:** 4 new specialized optimizers for curl/HTTP, GitHub CLI, ESLint, and database CLIs (psql, mysql, sqlplus).

## Goal

Extend ctx-optimizer to cover HTTP API testing, GitHub CLI output, JavaScript linting, and database query results — high-noise commands common in a Java/Spring Boot + TypeScript/React stack.

## Architecture

Same pattern as the previous 7 optimizers (Gradle, Tsc, Jest, etc.):

1. Add 4 new `InputType` values: `CURL`, `GH_CLI`, `ESLINT`, `DATABASE`
2. Extend `InputDetector.detect()` with new command-prefix cases
3. Create 4 optimizer classes in their own packages
4. Register in `CtxCommand.defaultEngine()` before `GenericOptimizer`

No changes to `OptimizerEngine`, `OptimizationInput`, `ClaudeHookAdapter`, or existing optimizers.

### Package Structure

```
src/main/java/com/company/ctx/optimizers/
├── http/CurlOptimizer.java         (new)
├── github/GhOptimizer.java         (new)
├── lint/EslintOptimizer.java       (new)
└── database/DatabaseOptimizer.java (new)
```

### Detection (InputDetector additions)

| Command prefix | InputType |
|---|---|
| `curl`, `wget` | `CURL` |
| `gh ` | `GH_CLI` |
| `eslint`, `npx eslint`, `pnpm eslint` | `ESLINT` |
| `psql`, `mysql`, `sqlplus` | `DATABASE` |

Detection order: added after existing `grep`/`rg` detection, before content fallback. `firstMeaningfulToken()` already handles `npx` prefix normalization.

## Files to Create or Modify

**Modify:**
- `src/main/java/com/company/ctx/core/InputType.java` — add 4 new values
- `src/main/java/com/company/ctx/core/InputDetector.java` — add detection cases
- `src/main/java/com/company/ctx/cli/CtxCommand.java` — register 4 new optimizers

**Create (main):**
- `src/main/java/com/company/ctx/optimizers/http/CurlOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/github/GhOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/lint/EslintOptimizer.java`
- `src/main/java/com/company/ctx/optimizers/database/DatabaseOptimizer.java`

**Create (test):**
- `src/test/java/com/company/ctx/optimizers/http/CurlOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/github/GhOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/lint/EslintOptimizerTest.java`
- `src/test/java/com/company/ctx/optimizers/database/DatabaseOptimizerTest.java`

## Optimizer Specifications

### CurlOptimizer

**Detects:** command starts with `curl` or `wget`

**Keeps:**
- HTTP status line: `HTTP/1.1 200 OK` or `HTTP/2 200`
- Relevant response headers: `Content-Type`, `Content-Length`, `Location`, `X-RateLimit-*`, `X-RateLimit-Remaining`, `X-Request-Id`, `WWW-Authenticate`
- Response body:
  - JSON (`Content-Type: application/json` or body starts with `{` or `[`): first 50 lines, then `[... N more lines]`
  - Non-JSON (HTML, plain text): replaced with `[HTML/text response — N bytes]`

**Removes:**
- curl progress bar lines (`% Total`, `% Received`, `Dload`, `Upload`)
- Noise headers: `Date`, `Server`, `Cache-Control`, `Vary`, `ETag`, `Expires`, `Pragma`, `X-Powered-By`, `X-Frame-Options`
- wget progress output

**Zero-body case:** if body is empty, emit only status line + kept headers

**Status:** `FAILED` if HTTP status ≥ 400, `SUCCESS` otherwise

**Output example:**
```
HTTP/2 201
Content-Type: application/json
X-Request-Id: abc-123

{
  "id": 42,
  "name": "Isaac",
  "email": "i@example.com"
}
```

---

### GhOptimizer

**Detects:** command starts with `gh ` (with trailing space, to avoid false matches)

**Subcommand detection:** inspect `input.command()` for the second token after `gh`:

#### `gh pr list` / `gh issue list`
**Keeps:** number (`#123`), title, state (OPEN/CLOSED/MERGED), author, label names
**Removes:** full URLs, created/updated timestamps, branch names in list view, padding whitespace

#### `gh pr view` / `gh issue view`
**Keeps:** title, number, state, author, body (first 20 lines + `[... N more lines]`), last 2 comments (author + first 5 lines each)
**Removes:** full comment thread beyond last 2, all reaction counts, assignees section if empty, milestone if unset

#### `gh run list` / `gh workflow list`
**Keeps:** workflow name, status symbol (✓ = completed/success, ✗ = failure, ⏳ = in_progress), conclusion, branch, elapsed time
**Removes:** long URLs, run IDs, commit SHA in list view, redundant column headers if output is short

#### `gh run view`
**Keeps:** failed steps with their error output (first 20 lines per step), overall conclusion
**Removes:** all passing step details, timing of passing steps

**Unrecognized `gh` subcommand** (e.g. `gh auth status`, `gh repo clone`): `GhOptimizer` receives all `GH_CLI` input types. For subcommands not in the known list, return the raw output unchanged with a line-count summary in the `summary` field and `SUCCESS` status.

**Status:** `FAILED` if output contains `failed` or `✗` or HTTP error, `SUCCESS` otherwise

**Output example (`gh pr list`):**
```
#42  Add GradleOptimizer       OPEN    isaac    feat/gradle
#41  Fix metrics recording     MERGED  isaac    fix/metrics
#40  Initial implementation    MERGED  isaac    feat/init

3 pull requests
```

---

### EslintOptimizer

**Detects:** command starts with `eslint` or resolves to `eslint` via `firstMeaningfulToken()` (handles `npx eslint`, `pnpm eslint`)

**Output format — grouped by file (RTK-style):**

```
src/components/Button.tsx   3 errors, 1 warning
  12:5   error    no-unused-vars   'onClick' is defined but never used
  22:3   warning  no-console       Unexpected console statement
  31:1   error    no-undef         'window' is not defined

src/api/client.ts   1 error
  8:1    error    import/no-cycle  Dependency cycle detected

Summary: 4 errors, 1 warning — top rules: no-unused-vars (2), no-undef (1), import/no-cycle (1)
```

**Keeps:**
- File path (relative)
- Per-file error/warning count header
- Each violation: `line:col  severity  rule-name  message` (message truncated at 80 chars)
- Summary line: total counts + top 3 violated rules with counts

**Removes:**
- ANSI color codes
- Blank lines between file sections
- Verbose rule descriptions (keep rule name only, not the full help text)
- `✖ N problems (X errors, Y warnings)` footer (recalculated in summary)

**Zero-problems case:** `✓ 0 ESLint problems`

**Status:** `FAILED` if any errors (not just warnings), `SUCCESS` if only warnings or zero problems

---

### DatabaseOptimizer

**Detects:** command starts with `psql`, `mysql`, or `sqlplus`

**Dialect-aware welcome banner stripping:**
- psql: lines matching `psql (X.Y.Z)`, `SSL connection`, `Type "help" for help`
- mysql: lines matching `mysql Ver`, `Copyright`, `Oracle Corporation`, `Reading table information`
- sqlplus: lines matching `SQL*Plus`, `Copyright`, `Connected to:`, `Oracle Database`

**Result set handling:**
- Column header line(s): always kept
- Separator line (`---+---` for psql, `+---+` for mysql): kept once
- Data rows: first 20 rows kept, then `[... N more rows]`
- Row count line: always kept (`(42 rows)`, `42 rows in set (0.01 sec)`, `42 rows selected`)
- Timing line: kept if present (`Time: 0.123 ms`, `Elapsed: 00:00:00.01`)

**Error handling:**
- `ERROR:` / `FATAL:` / `PANIC:` (psql) → always kept
- `ERROR XXXX (state):` (mysql) → always kept
- `ORA-XXXXX:` (sqlplus) → always kept

**Removes:**
- Welcome banners (see above)
- Repeated prompt lines (`postgres=#`, `mysql>`, `SQL>`)
- Empty lines between result sets
- `NOTICE:` and `HINT:` lines unless they immediately follow an ERROR

**Multiple result sets:** each set gets its own header + first 20 rows. Total row counts summed in summary.

**Status:** `FAILED` if any ERROR/FATAL/ORA- line present, `SUCCESS` otherwise

**Output example (psql):**
```
 id | name  | email
----+-------+------------------
  1 | Isaac | i@example.com
  2 | Ana   | a@example.com
[... 40 more rows]
(42 rows)
Time: 1.234 ms
```

## Testing

One test class per optimizer. Each covers:

1. **`supports()` contract** — true only for its `InputType`, false for others
2. **Happy path** — typical real-world output → verify signal kept, noise absent
3. **Empty output** — no exception, SUCCESS result
4. **Type-specific cases:**

| Optimizer | Additional test cases |
|---|---|
| CurlOptimizer | JSON body kept + truncated at 50 lines; HTML body replaced with byte count; status ≥ 400 → FAILED; progress bar lines removed; relevant headers kept, noise headers removed |
| GhOptimizer | `gh pr list` keeps number/title/state, drops URLs; `gh run view` keeps only failed steps; `gh issue view` keeps body first 20 lines + last 2 comments |
| EslintOptimizer | Grouped by file with counts; zero problems → `✓ 0 ESLint problems`; summary shows top rules; ANSI stripped; errors → FAILED, warnings-only → SUCCESS |
| DatabaseOptimizer | psql banner removed; first 20 rows kept + truncation notice; row count line kept; ERROR lines kept; mysql and sqlplus banners also removed; ORA- errors kept |

**InputDetectorTest additions:**
- `curl -s url` → `CURL`
- `wget url` → `CURL`
- `gh pr list` → `GH_CLI`
- `gh run view 123` → `GH_CLI`
- `eslint src/` → `ESLINT`
- `npx eslint src/` → `ESLINT`
- `psql -U postgres mydb` → `DATABASE`
- `mysql -u root mydb` → `DATABASE`
- `sqlplus user/pass@db` → `DATABASE`

## Global Constraints

- All optimizers implement the existing `Optimizer` interface unchanged
- `optimize()` never throws — bad/empty input returns valid `OptimizationResult` with `SUCCESS`
- `supports()` checks `input.inputType() == InputType.X` for the optimizer's own type only
- `GenericOptimizer` remains the last-resort fallback
- No changes to existing optimizer behavior or tests
- ANSI pattern `\\x1B\\[[;\\d]*m` required for all ANSI stripping (real ESC byte, not bare bracket)
