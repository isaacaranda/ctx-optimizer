package com.company.ctx.optimizers.logs;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LogOptimizer implements Optimizer {

    private static final Pattern JSON_LOG_HEADER = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2} (\\d{2}:\\d{2}:\\d{2}\\.\\d+) (INFO|WARN|ERROR|DEBUG|TRACE) \\{\\s*$");

    private static final int MAX_INFO_LINES = 30;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.LOGS;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String logs = input.combinedOutput();
        if (logs.isBlank()) {
            return empty(logs);
        }
        List<String> lines = logs.lines().toList();
        return isJsonLogFormat(lines) ? optimizeJsonLogs(logs, lines) : optimizeSimpleLogs(logs, lines);
    }

    // --- JSON multi-line log mode ---

    private boolean isJsonLogFormat(List<String> lines) {
        return lines.stream()
                .limit(20)
                .anyMatch(l -> JSON_LOG_HEADER.matcher(l).matches());
    }

    private OptimizationResult optimizeJsonLogs(String raw, List<String> lines) {
        int total_info = 0, warnCount = 0, errorCount = 0, droppedCount = 0;
        List<String> errors   = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        // Deduplicate INFO by raw message text; track first formatted line + count
        Map<String, String> infoFirstLine = new LinkedHashMap<>();
        Map<String, int[]>  infoMsgCount  = new LinkedHashMap<>();

        String currentTime  = null;
        String currentLevel = null;
        List<String> bodyLines = new ArrayList<>();
        boolean inEntry = false;

        for (String line : lines) {
            Matcher hm = JSON_LOG_HEADER.matcher(line);
            if (hm.matches()) {
                currentTime  = hm.group(1);
                currentLevel = hm.group(2);
                bodyLines    = new ArrayList<>();
                inEntry      = true;
                continue;
            }
            if (inEntry) {
                if (line.strip().equals("}")) {
                    String msg = processEntry(currentTime, currentLevel, bodyLines,
                            errors, warnings, infoFirstLine, infoMsgCount);
                    switch (currentLevel) {
                        case "INFO"  -> { total_info++; infoMsgCount.computeIfAbsent(msg, k -> new int[]{0})[0]++; }
                        case "WARN"  -> warnCount++;
                        case "ERROR" -> errorCount++;
                        default      -> droppedCount++;
                    }
                    inEntry = false;
                } else {
                    bodyLines.add(line);
                }
            }
        }

        List<String> details = new ArrayList<>();
        details.addAll(errors);
        details.addAll(warnings);

        int infoShown = 0;
        for (Map.Entry<String, String> e : infoFirstLine.entrySet()) {
            if (infoShown >= MAX_INFO_LINES) {
                details.add("[... " + (total_info - infoShown) + " more INFO lines]");
                break;
            }
            int count = infoMsgCount.getOrDefault(e.getKey(), new int[]{1})[0];
            details.add(count > 1 ? e.getValue() + "  x" + count : e.getValue());
            infoShown++;
        }

        List<String> summary = buildSummary(total_info, warnCount, errorCount, droppedCount);
        return makeResult(raw, summary, details);
    }

    /** Formats and routes one parsed log entry. Returns raw message text (used as dedup key). */
    private String processEntry(String time, String level, List<String> bodyLines,
                                List<String> errors, List<String> warnings,
                                Map<String, String> infoFirstLine,
                                Map<String, int[]> infoMsgCount) {
        String message    = extractField(bodyLines, "message");
        String loggerName = extractField(bodyLines, "logger_name");
        String requestId  = extractField(bodyLines, "request_id");

        String shortLogger = lastSegment(loggerName);
        String shortMsg    = message.length() > 100 ? message.substring(0, 100) + "…" : message;
        String reqTag      = requestId.isEmpty() ? ""
                : "  [req=" + requestId.substring(0, Math.min(8, requestId.length())) + "]";
        String formatted   = time + "  " + level + "  [" + shortLogger + "]  " + shortMsg + reqTag;

        switch (level) {
            case "ERROR" -> errors.add(formatted);
            case "WARN"  -> warnings.add(formatted);
            case "INFO"  -> infoFirstLine.putIfAbsent(message, formatted);
            // DEBUG/TRACE dropped
        }
        return message;
    }

    private String extractField(List<String> bodyLines, String fieldName) {
        String prefix = "\"" + fieldName + "\": \"";
        for (String line : bodyLines) {
            String stripped = line.strip();
            if (stripped.startsWith(prefix)) {
                String value = stripped.substring(prefix.length());
                if (value.endsWith("\",")) value = value.substring(0, value.length() - 2);
                else if (value.endsWith("\"")) value = value.substring(0, value.length() - 1);
                return value;
            }
        }
        return "";
    }

    private String lastSegment(String dotted) {
        if (dotted.isBlank()) return "";
        int dot = dotted.lastIndexOf('.');
        return dot >= 0 ? dotted.substring(dot + 1) : dotted;
    }

    private List<String> buildSummary(int info, int warn, int error, int dropped) {
        List<String> s = new ArrayList<>();
        s.add("INFO: " + info);
        s.add("WARN: " + warn);
        s.add("ERROR: " + error);
        if (dropped > 0) s.add("DEBUG/TRACE: " + dropped + " (dropped)");
        return s;
    }

    // --- Simple single-line log mode (original behaviour) ---

    private OptimizationResult optimizeSimpleLogs(String logs, List<String> lines) {
        int info = 0, warn = 0, error = 0;
        Map<String, Integer> messages = new LinkedHashMap<>();
        for (String line : lines) {
            if (line.contains(" INFO "))  info++;
            if (line.contains(" WARN "))  warn++;
            if (line.contains(" ERROR ")) error++;
            String message = line.replaceFirst("^\\S+\\s+\\S+\\s+(INFO|WARN|ERROR|DEBUG|TRACE)\\s+", "");
            if (!message.equals(line)) {
                messages.merge(message, 1, Integer::sum);
            }
        }
        List<String> summary = List.of("INFO: " + info, "WARN: " + warn, "ERROR: " + error);
        List<String> details = new ArrayList<>();
        messages.forEach((message, count) -> {
            if (count > 1 || message.toUpperCase().contains("ERROR") || message.contains("Timeout")) {
                details.add(message + " x" + count);
            }
        });
        return makeResult(logs, summary, details);
    }

    // --- Shared helpers ---

    private OptimizationResult makeResult(String raw, List<String> summary, List<String> details) {
        String rendered = String.join("\n", details);
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS, summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(), summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.<Finding>of(), List.of(), false);
    }

    private OptimizationResult empty(String raw) {
        return makeResult(raw, List.of("INFO: 0", "WARN: 0", "ERROR: 0"), List.of());
    }

    @Override
    public String name() {
        return "LogOptimizer";
    }
}
