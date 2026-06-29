package com.company.ctx.optimizers.lint;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class EslintOptimizer implements Optimizer {

    private static final Pattern ANSI       = Pattern.compile("\\x1B\\[[;\\d]*m");
    private static final Pattern FILE_PATH  = Pattern.compile(".+\\.(js|ts|jsx|tsx|mjs|cjs|vue|svelte)$");
    private static final int MAX_MSG_LENGTH = 80;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.ESLINT;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String raw = input.combinedOutput();
        String output = ANSI.matcher(raw.isBlank() ? "" : raw).replaceAll("").strip();

        if (output.isEmpty()) return success(input);

        List<String> details = new ArrayList<>();
        Map<String, Integer> ruleCounts = new LinkedHashMap<>();
        int totalErrors = 0, totalWarnings = 0;

        String currentFile      = null;
        int    fileErrors       = 0;
        int    fileWarnings     = 0;
        List<String> fileLines  = new ArrayList<>();

        for (String line : output.lines().toList()) {
            String stripped = line.strip();
            if (stripped.isBlank()) continue;

            // Skip ESLint footer line (✖ N problems...)
            if (stripped.startsWith("✖") || stripped.startsWith("✔") || stripped.startsWith("✓") ||
                stripped.contains(" problems") || stripped.contains(" problem (")) continue;

            // File path line
            if (FILE_PATH.matcher(stripped).matches()) {
                flushFile(currentFile, fileErrors, fileWarnings, fileLines, details);
                // Make path relative from "src/" if possible
                int srcIdx = stripped.indexOf("/src/");
                currentFile = srcIdx >= 0 ? stripped.substring(srcIdx + 1) : stripped;
                fileErrors = 0; fileWarnings = 0; fileLines = new ArrayList<>();
                continue;
            }

            // Violation line: "  12:5   error/warning   rule-id   message"
            // Split by 2+ spaces after stripping
            String[] parts = stripped.split("\\s{2,}");
            if (parts.length >= 3 && (parts[1].equals("error") || parts[1].equals("warning"))) {
                String pos      = parts[0];
                String severity = parts[1];
                String rest     = parts.length > 3
                        ? String.join("  ", Arrays.copyOfRange(parts, 2, parts.length - 1))
                        : (parts.length == 3 ? parts[2] : "");
                String ruleId   = parts[parts.length - 1];

                String msg = rest.length() > MAX_MSG_LENGTH
                        ? rest.substring(0, MAX_MSG_LENGTH) + "…" : rest;
                fileLines.add(String.format("  %s  %-8s  %-25s  %s", pos, severity, ruleId, msg));
                ruleCounts.merge(ruleId, 1, Integer::sum);
                if (severity.equals("error")) { totalErrors++; fileErrors++; }
                else                          { totalWarnings++; fileWarnings++; }
            }
        }
        flushFile(currentFile, fileErrors, fileWarnings, fileLines, details);

        if (totalErrors == 0 && totalWarnings == 0) return success(input);

        String topRules = ruleCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .collect(Collectors.joining(", "));
        String summaryLine = "Summary: " + totalErrors + " error" + (totalErrors != 1 ? "s" : "")
                + ", " + totalWarnings + " warning" + (totalWarnings != 1 ? "s" : "")
                + (topRules.isEmpty() ? "" : " — top rules: " + topRules);

        List<String> summary  = List.of(summaryLine);
        String rendered       = summaryLine + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                totalErrors > 0 ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                (int) raw.lines().count(), summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private void flushFile(String file, int errors, int warnings, List<String> lines, List<String> details) {
        if (file == null || lines.isEmpty()) return;
        String header = file + "  " + errors + " error" + (errors != 1 ? "s" : "")
                + (warnings > 0 ? ", " + warnings + " warning" + (warnings != 1 ? "s" : "") : "");
        details.add(header);
        details.addAll(lines);
    }

    private OptimizationResult success(OptimizationInput input) {
        String raw = input.combinedOutput();
        String msg = "✓ 0 ESLint problems";
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of(msg), List.of(), raw,
                (int) raw.lines().count(), 1,
                raw.getBytes(StandardCharsets.UTF_8).length,
                msg.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "EslintOptimizer"; }
}
