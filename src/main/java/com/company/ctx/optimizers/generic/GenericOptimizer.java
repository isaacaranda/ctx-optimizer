package com.company.ctx.optimizers.generic;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class GenericOptimizer implements Optimizer {
    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GENERIC || input.inputType() == null;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> lines = output.isBlank() ? List.of() : output.lines().toList();
        List<String> details = new ArrayList<>();
        details.add("First lines:");
        lines.stream().limit(40).forEach(line -> details.add("- " + line));
        if (lines.size() > 80) {
            details.add("Omitted lines: " + Math.max(0, lines.size() - 80));
        }
        if (lines.size() > 40) {
            details.add("Last lines:");
            lines.stream().skip(Math.max(40, lines.size() - 40)).forEach(line -> details.add("- " + line));
        }

        int optimizedLines = details.size() + 1;
        return new OptimizationResult(
                name(),
                OptimizationStatus.SUCCESS,
                List.of("Original lines: " + lines.size()),
                details,
                output,
                lines.size(),
                optimizedLines,
                output.getBytes(StandardCharsets.UTF_8).length,
                String.join("\n", details).getBytes(StandardCharsets.UTF_8).length,
                List.<Finding>of(),
                List.of(),
                lines.size() > 80
        );
    }

    @Override
    public String name() {
        return "GenericOptimizer";
    }
}
