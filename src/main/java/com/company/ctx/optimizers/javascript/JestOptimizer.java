package com.company.ctx.optimizers.javascript;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class JestOptimizer implements Optimizer {

    private static final int MAX_STACK_FRAMES = 3;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.JEST;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return empty(input);
        }

        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        boolean inCoverage = false;
        boolean inFailure  = false;
        int     stackFrames = 0;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();

            // Coverage table: starts with ------- or header row
            if (stripped.startsWith("----------|") || stripped.startsWith("File      |")) {
                inCoverage = true;
            }

            // Check for summary lines before coverage continue
            // (Summary lines appear immediately after coverage table with no blank line)
            if (inCoverage && (stripped.startsWith("Test Suites:") || stripped.startsWith("Tests:") || stripped.startsWith("Time:"))) {
                inCoverage = false;
                // Fall through to summary line processing below
            }

            if (inCoverage) {
                if (stripped.isBlank()) inCoverage = false;
                continue;
            }

            // Suite PASS / FAIL lines
            if (stripped.matches("(PASS|FAIL)\\s+.+")) { details.add(stripped); continue; }

            // Failure header "● Suite › test name"
            if (stripped.startsWith("●")) {
                inFailure   = true;
                stackFrames = 0;
                details.add(stripped);
                continue;
            }

            // Summary lines
            if (stripped.startsWith("Test Suites:") || stripped.startsWith("Tests:") || stripped.startsWith("Time:")) {
                summary.add(stripped);
                continue;
            }
            if (stripped.startsWith("Snapshots:")) continue;

            if (inFailure) {
                // Skip Jest-internal stack frames
                if (stripped.startsWith("at ") && stripped.contains("node_modules")) continue;
                // Keep user stack frames up to MAX
                if (stripped.startsWith("at ")) {
                    if (stackFrames < MAX_STACK_FRAMES) { details.add("  " + stripped); stackFrames++; }
                    continue;
                }
                // Skip source preview ("  > 23 |" or "       |")
                if (stripped.matches(">?\\s*\\d+\\s*\\|.*") || stripped.matches("\\^+")) continue;
                // Keep error messages and test names
                if (!stripped.isBlank() && !stripped.startsWith("✓") && !stripped.startsWith("✗")) {
                    details.add(stripped);
                }
            }
        }

        boolean failed = output.lines().anyMatch(line -> line.strip().startsWith("FAIL "));
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                (int) output.lines().count(), summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult empty(OptimizationInput input) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("No jest output"), List.of(), "", 0, 1, 0, 0, List.of(), List.of(), false);
    }

    @Override
    public String name() { return "JestOptimizer"; }
}
