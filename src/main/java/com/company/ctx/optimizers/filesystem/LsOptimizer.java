package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LsOptimizer implements Optimizer {

    private static final int PASS_THROUGH_THRESHOLD = 20;
    // Matches: permissions links owner group size date name
    private static final Pattern LONG_LINE = Pattern.compile(
            "^[dlrwx\\-]{10}\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+(\\w+\\s+\\d+\\s+[\\d:]+)\\s+(.+)$");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.LS;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();

        if (lines.size() <= PASS_THROUGH_THRESHOLD) {
            return passThrough(input, output, lines.size());
        }

        // Detect long format
        boolean longFormat = lines.stream().anyMatch(l -> LONG_LINE.matcher(l).matches());

        if (longFormat) {
            return optimizeLongFormat(input, output, lines);
        }

        // Plain ls — keep all, add count
        List<String> kept = new ArrayList<>(lines);
        kept.add("(" + lines.size() + " entries)");
        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("(" + lines.size() + " entries)"),
                lines, output, lines.size(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult optimizeLongFormat(OptimizationInput input, String output, List<String> lines) {
        List<String> dirs  = new ArrayList<>();
        List<String> files = new ArrayList<>();

        for (String line : lines) {
            if (line.startsWith("total")) continue;
            Matcher m = LONG_LINE.matcher(line);
            if (!m.matches()) continue;
            String size = m.group(1);
            String date = m.group(2);
            String name = m.group(3);
            if (name.equals(".") || name.equals("..")) continue;
            String formatted = String.format("%6s  %s  %s", size, date, name);
            if (line.startsWith("d")) dirs.add(formatted);
            else files.add(formatted);
        }

        List<String> kept = new ArrayList<>();
        kept.addAll(dirs);
        kept.addAll(files);
        String summary = dirs.size() + " dir(s), " + files.size() + " file(s)";
        kept.add(summary);

        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(summary), kept.subList(0, kept.size() - 1), output,
                (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult passThrough(OptimizationInput input, String output, int lines) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(), List.of(output), output, lines, lines,
                output.getBytes(StandardCharsets.UTF_8).length,
                output.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "LsOptimizer"; }
}
