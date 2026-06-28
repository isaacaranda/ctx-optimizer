package com.company.ctx.optimizers.logs;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class JavaStacktraceOptimizer implements Optimizer {
    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.JAVA_STACKTRACE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String stacktrace = input.combinedOutput();
        List<String> lines = stacktrace.lines().toList();
        String topLevel = lines.stream().filter(line -> line.contains("Exception") || line.contains("Error")).findFirst().orElse("unknown");
        String root = lines.stream()
                .filter(line -> line.trim().startsWith("Caused by:"))
                .reduce((first, second) -> second)
                .map(line -> line.trim().substring("Caused by:".length()).trim())
                .orElse(topLevel);
        List<String> details = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("at com.")) {
                details.add(trimmed.substring(3));
            }
        }
        List<String> summary = List.of("Top-level exception: " + topLevel.trim(), "Root exception: " + root);
        return new OptimizationResult(name(), OptimizationStatus.FAILED, summary, details, stacktrace,
                stacktrace.isBlank() ? 0 : lines.size(), summary.size() + details.size(),
                stacktrace.getBytes(StandardCharsets.UTF_8).length,
                String.join("\n", details).getBytes(StandardCharsets.UTF_8).length,
                List.<Finding>of(), List.of(), false);
    }

    @Override
    public String name() {
        return "JavaStacktraceOptimizer";
    }
}
