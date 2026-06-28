package com.company.ctx.optimizers.typescript;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

public final class TscOptimizer implements Optimizer {

    private static final Pattern TS_ERROR = Pattern.compile("(.+\\.tsx?)\\((\\d+),(\\d+)\\): error (TS\\d+): (.+)");
    private static final int MAX_ERRORS_PER_FILE = 3;
    private static final int MAX_LINE_LENGTH     = 120;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.TSC;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput().strip();
        if (output.isBlank() || output.startsWith("Found 0 errors")) {
            return success(input, "✓ 0 TypeScript errors");
        }

        Map<String, List<String>> byFile = new LinkedHashMap<>();
        List<String> globalErrors = new ArrayList<>();

        for (String line : output.lines().toList()) {
            if (line.startsWith("Found ") || line.isBlank()) continue;
            String truncated = line.length() > MAX_LINE_LENGTH
                    ? line.substring(0, MAX_LINE_LENGTH) + "…" : line;

            var m = TS_ERROR.matcher(line);
            if (m.find()) {
                byFile.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(truncated);
            } else if (line.startsWith("error TS")) {
                globalErrors.add(truncated);
            }
        }

        int totalErrors = byFile.values().stream().mapToInt(List::size).sum() + globalErrors.size();
        if (totalErrors == 0) return success(input, "✓ 0 TypeScript errors");

        List<String> summary = new ArrayList<>();
        List<String> details = new ArrayList<>();
        summary.add("TypeScript — " + totalErrors + " error" + (totalErrors == 1 ? "" : "s")
                + (byFile.isEmpty() ? "" : " in " + byFile.size() + " file" + (byFile.size() == 1 ? "" : "s")));

        byFile.forEach((file, errors) -> {
            int shown = Math.min(errors.size(), MAX_ERRORS_PER_FILE);
            details.addAll(errors.subList(0, shown));
            if (errors.size() > MAX_ERRORS_PER_FILE)
                details.add("  … and " + (errors.size() - MAX_ERRORS_PER_FILE) + " more error(s) in " + file);
        });
        details.addAll(globalErrors);

        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(), OptimizationStatus.FAILED, summary, details, output,
                (int) output.lines().count(), summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult success(OptimizationInput input, String msg) {
        String output = input.combinedOutput();
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS, List.of(msg), List.of(), output,
                (int) output.lines().count(), 1,
                output.getBytes(StandardCharsets.UTF_8).length, msg.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "TscOptimizer"; }
}
