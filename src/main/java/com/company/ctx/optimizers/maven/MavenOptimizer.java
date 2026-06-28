package com.company.ctx.optimizers.maven;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MavenOptimizer implements Optimizer {
    private static final Pattern TESTS = Pattern.compile("Tests run: (\\d+), Failures: (\\d+), Errors: (\\d+), Skipped: (\\d+)");
    private static final Pattern FAILED_TEST = Pattern.compile("\\s*\\[ERROR]\\s+([A-Za-z0-9_]+Test\\.[A-Za-z0-9_]+).*");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.MAVEN || input.command().startsWith("mvn");
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        summary.add(output.contains("BUILD FAILURE") ? "Status: FAILED" : "Status: SUCCESS");

        for (String line : output.lines().toList()) {
            Matcher tests = TESTS.matcher(line);
            if (tests.find()) {
                summary.add("Tests run: " + tests.group(1));
                summary.add("Failures: " + tests.group(2));
                summary.add("Errors: " + tests.group(3));
                summary.add("Skipped: " + tests.group(4));
            }
            if (line.contains(".java:[") || line.contains("COMPILATION ERROR")) {
                details.add(line.replace("[ERROR]", "").trim());
            }
            Matcher failedTest = FAILED_TEST.matcher(line);
            if (failedTest.matches()) {
                details.add(failedTest.group(1));
            }
        }

        return new OptimizationResult(name(), output.contains("BUILD FAILURE") ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output, output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(), output.getBytes(StandardCharsets.UTF_8).length,
                String.join("\n", summary).getBytes(StandardCharsets.UTF_8).length,
                List.<Finding>of(), List.of(), false);
    }

    @Override
    public String name() {
        return "MavenOptimizer";
    }
}
