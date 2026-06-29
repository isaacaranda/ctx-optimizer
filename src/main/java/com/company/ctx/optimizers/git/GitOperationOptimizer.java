package com.company.ctx.optimizers.git;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GitOperationOptimizer implements Optimizer {

    // Failure signals
    private static final Pattern FAILURE = Pattern.compile(
            "CONFLICT|rejected|^error:|^fatal:|^merge failed",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    // git commit success: "[branch sha] subject"
    private static final Pattern COMMIT_OK = Pattern.compile(
            "^\\[([\\w/.-]+)\\s+([0-9a-f]{5,12})\\]\\s+(.+)$");

    // git push branch line: "   abc..def  branch -> branch"
    private static final Pattern PUSH_REF = Pattern.compile(
            "\\s+([0-9a-f]+)\\.\\.([0-9a-f]+)\\s+(\\S+)\\s*->\\s*(\\S+)");

    // git pull fast-forward update line
    private static final Pattern PULL_UPDATE = Pattern.compile(
            "^Updating\\s+([0-9a-f]+)\\.\\.([0-9a-f]+)");

    // git checkout / switch
    private static final Pattern CHECKOUT_OK = Pattern.compile(
            "^(?:Switched to|Already on|Switched to a new) (?:branch|tag) '([^']+)'");

    // files-changed summary from commit/merge
    private static final Pattern FILES_CHANGED = Pattern.compile(
            "(\\d+) files? changed");

    // pass-through phrases — already minimal, keep verbatim
    private static final List<String> PASSTHROUGH = List.of(
            "nothing to commit",
            "already up to date",
            "everything up-to-date"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GIT_OPERATION;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        String lower = output.toLowerCase();

        // Check for pass-through phrases first
        for (String phrase : PASSTHROUGH) {
            if (lower.contains(phrase)) {
                // Find the actual line containing the phrase and return it
                String line = output.lines()
                        .filter(l -> l.toLowerCase().contains(phrase))
                        .findFirst().orElse(output.strip());
                return makeResult(input, output, List.of(line.strip()), false);
            }
        }

        // Detect failure
        boolean failed = FAILURE.matcher(output).find();
        if (failed) {
            // Keep first meaningful error line
            String errLine = output.lines()
                    .filter(l -> !l.isBlank())
                    .filter(l -> {
                        String s = l.toLowerCase();
                        return s.contains("conflict") || s.startsWith("error:") || s.startsWith("fatal:");
                    })
                    .findFirst()
                    .orElse(output.lines().filter(l -> !l.isBlank()).findFirst().orElse("FAILED"));
            return makeResult(input, output, List.of("FAILED: " + errLine.strip()), true);
        }

        // Determine operation from command tokens
        List<String> args = input.args();
        String op = args.size() >= 2 ? args.get(1).toLowerCase() : "";

        String condensed = switch (op) {
            case "commit" -> condensCommit(output);
            case "push"   -> condensPush(output);
            case "pull"   -> condensPull(output);
            case "fetch"  -> condensFetch(output);
            case "checkout", "switch" -> condensCheckout(output, args);
            case "merge"  -> condensMerge(output, args);
            case "rebase" -> condensRebase(output);
            case "stash"  -> condensStash(output);
            default       -> firstMeaningfulLine(output);
        };

        return makeResult(input, output, List.of(condensed), false);
    }

    private String condensCommit(String output) {
        for (String line : output.lines().toList()) {
            Matcher m = COMMIT_OK.matcher(line.strip());
            if (m.matches()) {
                String branch = m.group(1);
                String sha = m.group(2);
                String subject = m.group(3);
                Matcher fc = FILES_CHANGED.matcher(output);
                String files = fc.find() ? " | " + fc.group(0) : "";
                return "ok commit: " + subject + " (" + sha + ") on " + branch + files;
            }
        }
        return firstMeaningfulLine(output);
    }

    private String condensPush(String output) {
        Matcher m = PUSH_REF.matcher(output);
        if (m.find()) {
            return "ok push: " + m.group(3) + " → " + m.group(4)
                    + " (" + m.group(1).substring(0, Math.min(7, m.group(1).length()))
                    + ".." + m.group(2).substring(0, Math.min(7, m.group(2).length())) + ")";
        }
        if (output.toLowerCase().contains("up-to-date") || output.toLowerCase().contains("up to date")) {
            return "ok push: up to date";
        }
        return "ok push: " + firstMeaningfulLine(output);
    }

    private String condensPull(String output) {
        Matcher m = PULL_UPDATE.matcher(output);
        if (m.find()) {
            return "ok pull: updated " + m.group(1).substring(0, Math.min(7, m.group(1).length()))
                    + ".." + m.group(2).substring(0, Math.min(7, m.group(2).length()));
        }
        return "ok pull: " + firstMeaningfulLine(output);
    }

    private String condensFetch(String output) {
        if (output.isBlank()) return "ok fetch: up to date";
        return "ok fetch: " + firstMeaningfulLine(output);
    }

    private String condensCheckout(String output, List<String> args) {
        Matcher m = CHECKOUT_OK.matcher(output);
        if (m.find()) {
            return "ok checkout: " + m.group(1);
        }
        // Fall back to branch name from args
        String branch = args.size() >= 3 ? args.get(2) : "?";
        return "ok checkout: " + branch;
    }

    private String condensMerge(String output, List<String> args) {
        String branch = args.size() >= 3 ? args.get(2) : "?";
        return "ok merge: " + branch;
    }

    private String condensRebase(String output) {
        return "ok rebase: " + firstMeaningfulLine(output);
    }

    private String condensStash(String output) {
        return "ok stash: " + firstMeaningfulLine(output);
    }

    private String firstMeaningfulLine(String output) {
        return output.lines()
                .map(String::strip)
                .filter(l -> !l.isBlank())
                // Skip pure progress lines
                .filter(l -> !l.matches(".*\\d+%.*done\\.?") && !l.startsWith("remote:"))
                .findFirst()
                .orElse("[no output]");
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, boolean failed) {
        String rendered = String.join("\n", summary);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, List.of(), raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GitOperationOptimizer"; }
}
