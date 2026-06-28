# Balanced Git Diff Design

## Goal

Preserve enough changed code for Claude to explain and review a diff while still removing repetitive or generated content.

## Behavior

The optimizer keeps the file summary, every hunk header, and representative changed/context lines. A hunk of at most 16 body lines is kept in full; larger hunks retain the first 8 and last 8 lines with an explicit omitted-line marker. Output is capped at 80 detail lines per file and 320 globally.

Generated dependency lockfiles (`package-lock.json`, `yarn.lock`, `pnpm-lock.yaml`, `Cargo.lock`, and `*.lock`) retain file counts and hunk headers but omit body content. Truncation sets `truncated=true` and adds warnings.

Metrics continue to describe optimized semantic content, while the text renderer labels them as content lines rather than final rendered lines.

## Verification

Tests cover preserved hunks, head/tail truncation, generated-file omission, secret detection, caps, and metric wording. The real `app-agendly` diff is used for a final before/after validation.
