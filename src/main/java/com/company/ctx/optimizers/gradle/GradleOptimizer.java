package com.company.ctx.optimizers.gradle;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class GradleOptimizer implements Optimizer {

    private static final Pattern FAILED_TASK   = Pattern.compile("> Task :.+ FAILED");
    private static final Pattern TEST_RESULTS  = Pattern.compile("\\d+ tests? completed.*");
    private static final Pattern TEST_FAILED   = Pattern.compile(".+ > .+ FAILED");
    private static final Pattern COMPILE_ERROR = Pattern.compile(".+\\.java:\\d+: error:.*");
    private static final int MAX_STACK_FRAMES  = 5;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GRADLE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return result(input, output, List.of("BUILD SUCCESSFUL"), List.of());
        }

        boolean buildFailed = output.contains("BUILD FAILED");
        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        summary.add(buildFailed ? "BUILD FAILED" : "BUILD SUCCESSFUL");

        int stackFrames = 0;
        boolean inWhatWentWrong = false;

        for (String line : output.lines().toList()) {
            String stripped = line.strip();

            if (stripped.startsWith("* What went wrong:")) { inWhatWentWrong = true; continue; }
            if (stripped.startsWith("* Try:")
                    || stripped.startsWith("* Get more help")
                    || stripped.startsWith("* Exception is:")) { inWhatWentWrong = false; }

            if (FAILED_TASK.matcher(stripped).find())      { details.add(stripped); continue; }
            if (COMPILE_ERROR.matcher(stripped).matches()) { details.add(stripped); continue; }
            if (TEST_RESULTS.matcher(stripped).matches())  { summary.add(stripped); continue; }
            if (TEST_FAILED.matcher(stripped).matches())   { details.add("  FAILED: " + stripped); continue; }

            if (inWhatWentWrong && stripped.startsWith(">")) { details.add(stripped); continue; }

            if (stripped.startsWith("at ") && stackFrames < MAX_STACK_FRAMES) {
                details.add(stripped);
                stackFrames++;
            }
        }

        return result(input, output, summary, details);
    }

    private OptimizationResult result(OptimizationInput input, String output,
                                      List<String> summary, List<String> details) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        boolean failed = summary.stream().anyMatch(l -> l.contains("FAILED"));
        return new OptimizationResult(
                name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GradleOptimizer"; }
}
