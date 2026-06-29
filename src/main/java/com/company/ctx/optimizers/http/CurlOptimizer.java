package com.company.ctx.optimizers.http;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CurlOptimizer implements Optimizer {

    private static final Pattern ANSI        = Pattern.compile("\\x1B\\[[;\\d]*m");
    private static final Pattern STATUS_LINE = Pattern.compile("^HTTP/(\\d+\\.?\\d*)\\s+(\\d{3})(.*)$");
    private static final Pattern HEADER_LINE = Pattern.compile("^([\\w-]+):\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROGRESS    = Pattern.compile("^\\s*\\d+\\s+\\d+.*%.*$|^\\s*%\\s+Total.*$");
    private static final int MAX_BODY_LINES  = 50;

    private static final Set<String> KEEP_HEADERS = Set.of(
            "content-type", "content-length", "location", "www-authenticate",
            "x-request-id", "x-ratelimit-limit", "x-ratelimit-remaining",
            "x-ratelimit-reset", "x-rate-limit-limit", "x-rate-limit-remaining",
            "retry-after"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.CURL;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return makeResult(input, output, List.of("[empty curl response]"), List.of(), false);
        }

        // Phase 1: strip curl metadata and ANSI
        List<String> cleaned = new ArrayList<>();
        for (String line : output.lines().toList()) {
            if (PROGRESS.matcher(line.strip()).matches()) continue;
            // curl -v prefixes: "* " = connection info, "> " = request, "< " = response
            if (line.startsWith("* ") || line.startsWith("> ")) continue;
            String c = line.startsWith("< ") ? line.substring(2) : line;
            cleaned.add(ANSI.matcher(c).replaceAll(""));
        }

        // Phase 2: parse status, headers, body
        List<String> summary   = new ArrayList<>();
        List<String> details   = new ArrayList<>();
        List<String> bodyLines = new ArrayList<>();
        boolean inHeaders = false;
        boolean inBody    = false;
        boolean isJson    = false;
        String contentType = null;
        int httpStatus    = 0;

        for (String line : cleaned) {
            Matcher sm = STATUS_LINE.matcher(line.strip());
            if (sm.matches()) {
                httpStatus = Integer.parseInt(sm.group(2));
                summary.add(line.strip());
                inHeaders = true;
                inBody    = false;
                bodyLines.clear();
                continue;
            }
            if (inHeaders) {
                if (line.isBlank()) { inHeaders = false; inBody = true; continue; }
                Matcher hm = HEADER_LINE.matcher(line.strip());
                if (hm.matches()) {
                    String name  = hm.group(1).toLowerCase();
                    String value = hm.group(2);
                    boolean keep = KEEP_HEADERS.contains(name)
                            || name.startsWith("x-ratelimit")
                            || name.startsWith("x-rate-limit");
                    if (keep) details.add(line.strip());
                    if (name.equals("content-type")) contentType = value.toLowerCase();
                }
                continue;
            }
            if (inBody) {
                bodyLines.add(line);
                continue;
            }
            // Body-only mode (no -i flag, no status line encountered yet)
            bodyLines.add(line);
        }

        // Detect JSON: Content-Type header or body starts with { or [
        if (contentType != null && contentType.contains("json")) {
            isJson = true;
        } else if (!bodyLines.isEmpty()) {
            String first = bodyLines.stream().filter(l -> !l.isBlank()).findFirst().orElse("").strip();
            isJson = first.startsWith("{") || first.startsWith("[");
        }

        // Add blank separator between headers and body
        if (!details.isEmpty() && !bodyLines.isEmpty()) details.add("");

        if (isJson) {
            int shown = Math.min(bodyLines.size(), MAX_BODY_LINES);
            details.addAll(bodyLines.subList(0, shown));
            if (bodyLines.size() > MAX_BODY_LINES) {
                details.add("[... " + (bodyLines.size() - MAX_BODY_LINES) + " more lines]");
            }
        } else if (!bodyLines.isEmpty()) {
            long bytes = bodyLines.stream()
                    .mapToLong(l -> l.getBytes(StandardCharsets.UTF_8).length + 1L)
                    .sum();
            details.add("[HTML/text response — " + bytes + " bytes]");
        }

        if (summary.isEmpty()) summary.add("[curl response — no HTTP status detected]");

        return makeResult(input, output, summary, details, httpStatus >= 400);
    }

    private OptimizationResult makeResult(OptimizationInput input, String output,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "CurlOptimizer"; }
}
