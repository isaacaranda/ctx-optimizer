package com.company.ctx.optimizers.search;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GrepOptimizer implements Optimizer {

    private static final Pattern ANSI       = Pattern.compile("\\x1B\\[[;\\d]*m");
    private static final Pattern MATCH_LINE = Pattern.compile("^([^:]+):(\\d+):(.+)$");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GREP;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return noMatches(input);
        }

        List<String> kept = new ArrayList<>();
        Map<String, Integer> matchesPerFile = new LinkedHashMap<>();

        for (String line : output.lines().toList()) {
            String clean = ANSI.matcher(line).replaceAll("").strip();
            if (clean.isBlank() || clean.equals("--")) continue;
            // Skip rg summary lines ("N matches in M files")
            if (clean.matches("\\d+ match.*in \\d+ file.*")) continue;

            kept.add(clean);
            Matcher m = MATCH_LINE.matcher(clean);
            if (m.matches()) {
                matchesPerFile.merge(m.group(1), 1, Integer::sum);
            }
        }

        if (kept.isEmpty()) return noMatches(input);

        int total = matchesPerFile.values().stream().mapToInt(Integer::intValue).sum();
        String summary = total + " match" + (total == 1 ? "" : "es") +
                " in " + matchesPerFile.size() + " file" + (matchesPerFile.size() == 1 ? "" : "s");
        kept.add(summary);

        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(summary), kept.subList(0, kept.size() - 1), output,
                (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult noMatches(OptimizationInput input) {
        String output = input.combinedOutput();
        String msg    = "No matches found";
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(msg), List.of(), output,
                (int) output.lines().count(), 1,
                output.getBytes(StandardCharsets.UTF_8).length,
                msg.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "GrepOptimizer"; }
}
