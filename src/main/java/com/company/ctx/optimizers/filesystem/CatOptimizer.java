package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class CatOptimizer implements Optimizer {

    private static final int PASSTHROUGH_THRESHOLD = 50;
    private static final int HEAD_LINES = 30;
    private static final int TAIL_LINES = 10;
    private static final int JSON_MAX_LINES = 50;
    // Fraction of non-printable chars that signals binary content
    private static final double BINARY_THRESHOLD = 0.1;

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.CAT;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("0 lines, 0 B"), List.of(), false);
        }

        // Binary detection (check raw bytes)
        if (isBinary(output)) {
            int bytes = output.getBytes(StandardCharsets.UTF_8).length;
            List<String> summary = List.of("[binary file, " + bytes + " bytes]");
            return makeResult(input, output, summary, List.of(), false);
        }

        List<String> lines = output.lines().toList();
        int lineCount = lines.size();
        int byteCount = output.getBytes(StandardCharsets.UTF_8).length;
        String sizeStr = formatBytes(byteCount);

        List<String> summary = List.of(lineCount + " lines, " + sizeStr);

        // Small file: pass through
        if (lineCount < PASSTHROUGH_THRESHOLD) {
            return makeResult(input, output, summary, new ArrayList<>(lines), false);
        }

        // JSON detection: first non-blank line starts with { or [
        String firstNonBlank = lines.stream().filter(l -> !l.isBlank()).findFirst().orElse("");
        if (firstNonBlank.startsWith("{") || firstNonBlank.startsWith("[")) {
            return optimizeJson(input, output, lines, summary);
        }

        // Large text: head + tail truncation
        return optimizeHeadTail(input, output, lines, summary);
    }

    private OptimizationResult optimizeJson(OptimizationInput input, String raw,
                                            List<String> lines, List<String> summary) {
        List<String> details = new ArrayList<>();
        if (lines.size() <= JSON_MAX_LINES) {
            details.addAll(lines);
        } else {
            details.addAll(lines.subList(0, JSON_MAX_LINES));
            int omitted = lines.size() - JSON_MAX_LINES;
            details.add("[... " + omitted + " more lines omitted ...]");
        }
        return makeResult(input, raw, summary, details, false);
    }

    private OptimizationResult optimizeHeadTail(OptimizationInput input, String raw,
                                                List<String> lines, List<String> summary) {
        List<String> details = new ArrayList<>();

        int total = lines.size();
        int omitted = total - HEAD_LINES - TAIL_LINES;

        // Head
        details.addAll(lines.subList(0, HEAD_LINES));

        // Omission notice
        details.add("[... " + omitted + " lines omitted ...]");

        // Tail
        details.addAll(lines.subList(total - TAIL_LINES, total));

        return makeResult(input, raw, summary, details, true);
    }

    private boolean isBinary(String content) {
        if (content.indexOf('\0') >= 0) return true;
        long nonPrintable = content.chars()
                .filter(c -> c < 32 && c != '\n' && c != '\r' && c != '\t')
                .count();
        return content.length() > 0 && (double) nonPrintable / content.length() > BINARY_THRESHOLD;
    }

    private String formatBytes(int bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024));
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean truncated) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), truncated);
    }

    @Override
    public String name() { return "CatOptimizer"; }
}
