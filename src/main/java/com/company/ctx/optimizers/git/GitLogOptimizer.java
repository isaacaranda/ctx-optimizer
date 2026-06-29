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

    // Matches verbose "commit <hash>" lines (40-char SHA-1 or 64-char SHA-256)
    private static final Pattern COMMIT_LINE = Pattern.compile("^commit ([0-9a-f]{40,})$");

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
        String oldestDate = null;
        String newestDate = null;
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
                    if (newestDate == null) newestDate = isoDate;
                    if (totalCommits <= MAX_COMMITS) {
                        details.add(currentHash + "  " + isoDate + "  "
                                + (currentAuthor != null ? currentAuthor : "Unknown") + "  [no subject]");
                    } else {
                        skipped++;
                    }
                    oldestDate = isoDate;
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
                if (newestDate == null) newestDate = isoDate;
                if (totalCommits <= MAX_COMMITS) {
                    details.add(currentHash + "  " + isoDate + "  "
                            + (currentAuthor != null ? currentAuthor : "Unknown") + "  " + subject);
                } else {
                    skipped++;
                }
                oldestDate = isoDate;
                currentHash = null;
                expectSubject = false;
            }
        }

        // Flush last commit if subject was never found (e.g., truncated output)
        if (currentHash != null && currentDate != null) {
            totalCommits++;
            String isoDate = currentDate;
            if (newestDate == null) newestDate = isoDate;
            if (totalCommits <= MAX_COMMITS) {
                details.add(currentHash + "  " + isoDate + "  "
                        + (currentAuthor != null ? currentAuthor : "Unknown") + "  [no subject]");
            } else {
                skipped++;
            }
            oldestDate = isoDate;
        }

        if (skipped > 0) details.add("[... " + skipped + " more commits]");

        String summaryStr = totalCommits + " commits";
        if (oldestDate != null && newestDate != null && !oldestDate.equals(newestDate)) {
            summaryStr += " | " + oldestDate + " → " + newestDate;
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
