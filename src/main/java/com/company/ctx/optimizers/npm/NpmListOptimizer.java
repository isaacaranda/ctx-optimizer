package com.company.ctx.optimizers.npm;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class NpmListOptimizer implements Optimizer {

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.NPM_LIST;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return empty(input);
        }

        List<String> kept    = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        AtomicInteger topLevel = new AtomicInteger(0);
        AtomicInteger total    = new AtomicInteger(0);

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;

            // Root package line (no tree chars, no npm prefix)
            if (!stripped.startsWith("├") && !stripped.startsWith("└") &&
                !stripped.startsWith("│") && !stripped.startsWith("npm") &&
                !stripped.startsWith("|")) {
                kept.add(stripped);
                continue;
            }
            // Count total packages (all tree entries)
            if (stripped.startsWith("├") || stripped.startsWith("└") || stripped.startsWith("│")) {
                total.incrementAndGet();
            }
            // Top-level dependency: line starts with tree char AND the raw line has no leading whitespace
            if ((stripped.startsWith("├──") || stripped.startsWith("└──")) && !line.startsWith(" ") && !line.startsWith("\t") && !line.startsWith("│")) {
                kept.add(stripped);
                topLevel.incrementAndGet();
                continue;
            }
            // npm warn/error (skip fund notices)
            if (stripped.startsWith("npm warn") || stripped.startsWith("npm error") || stripped.startsWith("npm ERR")) {
                if (!stripped.contains("fund")) {
                    warnings.add(stripped);
                }
            }
        }

        kept.addAll(warnings);
        kept.add(topLevel.get() + " top-level packages (" + total.get() + " total)");

        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(kept.get(kept.size() - 1)),
                kept.subList(0, kept.size() - 1),
                output, (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult empty(OptimizationInput input) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("0 top-level packages (0 total)"), List.of(), "", 0, 1, 0, 0,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "NpmListOptimizer"; }
}
