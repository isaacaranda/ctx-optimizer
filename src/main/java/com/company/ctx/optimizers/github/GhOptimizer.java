package com.company.ctx.optimizers.github;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class GhOptimizer implements Optimizer {

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GH_CLI;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> args = input.args();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("[empty gh output]"), List.of(), false);
        }
        if (args.size() < 2) {
            return passThrough(input, output);
        }

        String sub1 = args.get(1);
        String sub2 = args.size() > 2 ? args.get(2) : "";

        return switch (sub1) {
            case "pr" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "pull requests");
                case "view"  -> optimizeView(input, output);
                default      -> passThrough(input, output);
            };
            case "issue" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "issues");
                case "view"  -> optimizeView(input, output);
                default      -> passThrough(input, output);
            };
            case "run" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "runs");
                case "view"  -> optimizeRunView(input, output);
                default      -> passThrough(input, output);
            };
            case "workflow" -> switch (sub2) {
                case "list"  -> optimizeList(input, output, "workflows");
                default      -> passThrough(input, output);
            };
            default -> passThrough(input, output);
        };
    }

    /** Strips URLs from list output lines and appends a count summary. */
    private OptimizationResult optimizeList(OptimizationInput input, String output, String itemLabel) {
        List<String> details = new ArrayList<>();
        int count = 0;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;
            if (stripped.startsWith("http://") || stripped.startsWith("https://")) continue;
            String clean = stripped.replaceAll("https?://\\S+", "").strip();
            if (clean.isBlank()) continue;
            details.add(clean);
            // Only count actual items (pr/issue: start with #; runs: start with ✓/✗; issues from number)
            if (clean.startsWith("#") || clean.startsWith("✓") || clean.startsWith("✗")
                    || Character.isDigit(clean.charAt(0))) {
                count++;
            }
        }

        List<String> summary = List.of(count + " " + itemLabel);
        return makeResult(input, output, summary, details, output.contains("✗"));
    }

    /** Keeps title, state, author, and body (first 20 lines) + last 2 comments. */
    private OptimizationResult optimizeView(OptimizationInput input, String output) {
        List<String> details = new ArrayList<>();
        List<String> bodyLines = new ArrayList<>();
        boolean inBody = false;
        int commentCount = 0;
        List<String> currentComment = new ArrayList<>();
        List<List<String>> comments = new ArrayList<>();

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            // Transition to body if we have headers and this is a non-header, non-empty, non-comment line
            if (!inBody && !details.isEmpty() && !stripped.contains(": ") && !stripped.isEmpty() && !stripped.startsWith("--")) {
                inBody = true;
            }
            // Key-value header lines (title:, state:, author:, labels:)
            if (!inBody && stripped.contains(": ") && !stripped.startsWith("--")) {
                details.add(stripped);
                if (stripped.startsWith("body:") || details.size() > 8) inBody = true;
                continue;
            }
            // Comment separator
            if (stripped.startsWith("-- Comment") || stripped.startsWith("--\n")) {
                if (!currentComment.isEmpty()) {
                    comments.add(new ArrayList<>(currentComment));
                    currentComment.clear();
                }
                commentCount++;
                continue;
            }
            if (commentCount > 0) {
                currentComment.add(stripped);
            } else if (inBody) {
                bodyLines.add(line);
            }
        }
        if (!currentComment.isEmpty()) comments.add(currentComment);

        // Body: first 20 lines
        int shown = Math.min(bodyLines.size(), 20);
        details.addAll(bodyLines.subList(0, shown));
        if (bodyLines.size() > 20) details.add("[... " + (bodyLines.size() - 20) + " more lines]");

        // Last 2 comments
        if (!comments.isEmpty()) {
            details.add("");
            int start = Math.max(0, comments.size() - 2);
            for (int i = start; i < comments.size(); i++) {
                details.add("-- Comment " + (i + 1) + " --");
                List<String> c = comments.get(i);
                int shownLines = Math.min(c.size(), 5);
                details.addAll(c.subList(0, shownLines));
                if (c.size() > 5) details.add("[... " + (c.size() - 5) + " more lines]");
            }
        }

        List<String> summary = List.of(details.isEmpty() ? "[gh view]" : details.get(0));
        return makeResult(input, output, summary, details, output.contains("✗"));
    }

    /** Keeps failed jobs/steps and their error output; removes passing steps. */
    private OptimizationResult optimizeRunView(OptimizationInput input, String output) {
        List<String> kept = new ArrayList<>();
        boolean inFailedStep = false;
        boolean inAnnotations = false;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            // Top-level status line (✗ or ✓ followed by workflow name)
            if (stripped.matches("[✗✓]\\s+.+·.*")) { kept.add(stripped); continue; }
            // "Triggered via" line
            if (stripped.startsWith("Triggered via")) { kept.add(stripped); continue; }
            // JOBS header
            if (stripped.equals("JOBS")) { kept.add(stripped); continue; }
            // ANNOTATIONS header
            if (stripped.equals("ANNOTATIONS")) { kept.add(stripped); inAnnotations = true; continue; }
            // Failed job/step lines
            if (stripped.startsWith("✗")) { kept.add(stripped); inFailedStep = true; continue; }
            // Passing step — skip and stop collecting error detail
            if (stripped.startsWith("✓")) { inFailedStep = false; continue; }
            // Error detail lines under a failed step
            if (inFailedStep && !stripped.isBlank()) { kept.add("  " + stripped); continue; }
            // Annotation lines (no bullet prefix)
            if (inAnnotations && !stripped.isEmpty()) { kept.add(stripped); }
        }

        boolean failed = output.contains("✗");
        List<String> summary = List.of(failed ? "Run FAILED" : "Run succeeded");
        return makeResult(input, output, summary, kept, failed);
    }

    private OptimizationResult passThrough(OptimizationInput input, String output) {
        List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();
        List<String> summary = List.of(lines.size() + " line(s)");
        return makeResult(input, output, summary, lines, output.contains("✗"));
    }

    private OptimizationResult makeResult(OptimizationInput input, String output,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GhOptimizer"; }
}
