package com.company.ctx.optimizers.kubectl;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class KubectlOptimizer implements Optimizer {

    private static final int MAX_LOG_LINES = 100;
    private static final int MAX_EVENTS = 10;

    // Pod status values that trigger FAILED
    private static final Pattern POD_FAILURE = Pattern.compile(
            "CrashLoopBackOff|Error|OOMKilled|ImagePullBackOff|ErrImagePull",
            Pattern.CASE_INSENSITIVE);

    // Lines to strip from describe output
    private static final java.util.Set<String> DESCRIBE_SKIP_SECTIONS = java.util.Set.of(
            "Labels:", "Annotations:", "Selector:", "Node-Selectors:", "Tolerations:"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.KUBECTL;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> args = input.args();
        String sub = args.size() >= 2 ? args.get(1).toLowerCase() : "";

        if (output.isBlank()) {
            return makeResult(input, output, List.of("[no kubectl output]"), List.of(), false);
        }

        return switch (sub) {
            case "get"      -> optimizeGet(input, output, args);
            case "logs"     -> optimizeLogs(input, output);
            case "describe" -> optimizeDescribe(input, output);
            default         -> passThrough(input, output);
        };
    }

    private OptimizationResult optimizeGet(OptimizationInput input, String output,
                                           List<String> args) {
        String resource = args.size() >= 3 ? args.get(2).toLowerCase() : "";

        boolean checkPods = resource.startsWith("pod") || resource.equals("all");
        boolean failed = false;

        List<String> lines = output.lines().toList();
        List<String> details = new ArrayList<>(lines.size());
        int ready = 0;
        int total = 0;

        for (String line : lines) {
            if (!line.isBlank()) details.add(line);
            if (checkPods && POD_FAILURE.matcher(line).find()) failed = true;
            if (checkPods && line.matches("\\S+\\s+\\d+/\\d+\\s+Running.*")) {
                ready++;
                total++;
            } else if (checkPods && line.matches("\\S+\\s+\\d+/\\d+\\s+.*")) {
                total++;
            }
        }

        String summaryText = resource.startsWith("pod")
                ? ready + "/" + total + " pods ready"
                : details.size() + " " + resource + " items";

        return makeResult(input, output, List.of(summaryText), details, failed);
    }

    private OptimizationResult optimizeLogs(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();

        // Deduplicate: track message → first line text + count
        Map<String, String> firstLine = new LinkedHashMap<>();
        Map<String, int[]> counts = new LinkedHashMap<>();

        for (String line : lines) {
            if (line.isBlank()) continue;
            // Dedup key: strip timestamp prefix (up to first space after 'Z' or after time)
            String key = stripTimestamp(line);
            if (!firstLine.containsKey(key)) {
                firstLine.put(key, line);
                counts.put(key, new int[]{1});
            } else {
                counts.get(key)[0]++;
            }
        }

        // Collect deduplicated lines (keep last MAX_LOG_LINES)
        List<String> deduped = new ArrayList<>();
        for (Map.Entry<String, String> entry : firstLine.entrySet()) {
            int count = counts.get(entry.getKey())[0];
            String display = entry.getValue();
            if (count > 1) display += "  [x" + count + "]";
            deduped.add(display);
        }

        List<String> kept;
        if (deduped.size() <= MAX_LOG_LINES) {
            kept = deduped;
        } else {
            kept = deduped.subList(deduped.size() - MAX_LOG_LINES, deduped.size());
        }

        return makeResult(input, output, List.of(kept.size() + " log lines"), kept, false);
    }

    private String stripTimestamp(String line) {
        // ISO timestamp prefix: "2026-06-29T10:00:00Z " or "2026-06-29 10:00:00 "
        return line.replaceFirst("^\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{4})?\\s+", "");
    }

    private OptimizationResult optimizeDescribe(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();
        List<String> kept = new ArrayList<>();
        List<String> eventLines = new ArrayList<>();

        boolean inSkipSection = false;
        boolean inEvents = false;

        for (String line : lines) {
            String stripped = line.strip();

            // Top-level lines (not indented) start new sections
            if (!line.startsWith(" ") && !stripped.isEmpty()) {
                if (stripped.startsWith("Events:")) {
                    inEvents = true;
                    inSkipSection = false;
                    kept.add(line);
                    continue;
                }
                inEvents = false;
                inSkipSection = DESCRIBE_SKIP_SECTIONS.stream().anyMatch(s -> stripped.startsWith(s));
            }

            if (inEvents) {
                if (!stripped.isBlank()) eventLines.add(line);
                continue;
            }

            if (!inSkipSection) kept.add(line);
        }

        // Keep last MAX_EVENTS event lines (skip header/separator)
        List<String> filteredEvents = eventLines.stream()
                .filter(l -> !l.strip().startsWith("----") && !l.strip().startsWith("Type"))
                .toList();
        int fromIdx = Math.max(0, filteredEvents.size() - MAX_EVENTS);
        kept.addAll(filteredEvents.subList(fromIdx, filteredEvents.size()));

        return makeResult(input, output, List.of("describe output"), kept, false);
    }

    private OptimizationResult passThrough(OptimizationInput input, String output) {
        List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();
        return makeResult(input, output, List.of(lines.size() + " lines"), lines, false);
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
    public String name() { return "KubectlOptimizer"; }
}
