package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FindOptimizer implements Optimizer {

    private static final int INDIVIDUAL_THRESHOLD = 20;
    private static final int MAX_GROUPS = 30;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.FIND;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("0 files"), List.of(), false);
        }

        List<String> lines = output.lines()
                .map(String::strip)
                .filter(l -> !l.isBlank())
                .toList();

        // Check for errors
        boolean failed = lines.stream().anyMatch(l ->
                l.contains("Permission denied") || l.contains("No such file or directory"));

        // Filter out error lines for counting
        List<String> filePaths = lines.stream()
                .filter(l -> !l.startsWith("find:"))
                .toList();

        List<String> errorLines = lines.stream()
                .filter(l -> l.startsWith("find:"))
                .toList();

        int total = filePaths.size();

        List<String> details;
        if (total < INDIVIDUAL_THRESHOLD) {
            details = new ArrayList<>(filePaths);
        } else {
            details = groupByDirectory(filePaths, total);
        }

        // Prepend error lines
        if (!errorLines.isEmpty()) {
            List<String> withErrors = new ArrayList<>(errorLines);
            withErrors.addAll(details);
            details = withErrors;
        }

        List<String> summary = List.of("Total: " + total + " files");
        return makeResult(input, output, summary, details, failed);
    }

    private List<String> groupByDirectory(List<String> paths, int total) {
        // Group by parent directory
        Map<String, Integer> dirCounts = new LinkedHashMap<>();
        for (String path : paths) {
            int lastSlash = path.lastIndexOf('/');
            String dir = lastSlash > 0 ? path.substring(0, lastSlash + 1) : "./";
            dirCounts.merge(dir, 1, Integer::sum);
        }

        List<String> details = new ArrayList<>();
        int shown = 0;
        int extraDirs = 0;
        int extraFiles = 0;

        for (Map.Entry<String, Integer> entry : dirCounts.entrySet()) {
            if (shown < MAX_GROUPS) {
                String dir = entry.getKey();
                int count = entry.getValue();
                details.add(String.format("%-60s%d files", dir, count));
                shown++;
            } else {
                extraDirs++;
                extraFiles += entry.getValue();
            }
        }

        if (extraDirs > 0) {
            details.add("[... " + extraDirs + " more directories, " + extraFiles + " more files]");
        }

        return details;
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "FindOptimizer"; }
}
