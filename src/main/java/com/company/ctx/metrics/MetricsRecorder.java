package com.company.ctx.metrics;

import com.company.ctx.core.OptimizationResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.function.Consumer;

/**
 * Records per-invocation optimization metrics and runs a daily data-retention purge.
 *
 * <p>Design constraints:
 * <ul>
 *   <li>All repository failures are caught and reported via the diagnostics consumer
 *       so they never block or alter Claude hook output.</li>
 *   <li>Bytes are measured as UTF-8 encoded length of the raw string, not char count.</li>
 *   <li>Lines are counted by the number of {@code '\n'} characters in the payload.</li>
 *   <li>The 15-day purge runs at most once per UTC calendar day, not on every call.</li>
 *   <li>No command text, paths, prompts, code, output, or secrets are stored —
 *       only numeric measurements and the optimizer name.</li>
 * </ul>
 * </p>
 */
public final class MetricsRecorder {

    private final MetricsRepository repository;
    private final Clock clock;
    private final Consumer<String> diagnostics;
    private LocalDate lastPurgeDate;

    public MetricsRecorder(MetricsRepository repository, Clock clock, Consumer<String> diagnostics) {
        this.repository = repository;
        this.clock = clock;
        this.diagnostics = diagnostics;
    }

    /**
     * Measures and persists an optimization event, then triggers a daily retention purge.
     *
     * @param sessionId          Claude Code session identifier
     * @param result             optimization result produced by the engine
     * @param originalPayload    raw payload (stdout + stderr) before optimization
     * @param replacementPayload optimized payload assigned to {@code updatedToolOutput.stdout}
     */
    public void record(String sessionId, OptimizationResult result,
                       String originalPayload, String replacementPayload) {
        Instant now = clock.instant();
        tryRecord(sessionId, result, originalPayload, replacementPayload, now);
        tryDailyPurge(now);
    }

    private void tryRecord(String sessionId, OptimizationResult result,
                           String originalPayload, String replacementPayload, Instant now) {
        try {
            long originalBytes = originalPayload.getBytes(StandardCharsets.UTF_8).length;
            long optimizedBytes = replacementPayload.getBytes(StandardCharsets.UTF_8).length;
            int originalLines = countLines(originalPayload);
            int optimizedLines = countLines(replacementPayload);

            OptimizationMetric metric = new OptimizationMetric(
                    now,
                    sessionId,
                    result.optimizerName(),
                    originalBytes,
                    optimizedBytes,
                    originalLines,
                    optimizedLines);
            repository.record(metric);
        } catch (Throwable t) {
            diagnostics.accept("[ctx-optimizer] metrics record error: " + t.getMessage());
        }
    }

    private void tryDailyPurge(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        if (lastPurgeDate != null && today.equals(lastPurgeDate)) {
            return;
        }
        try {
            repository.purgeOlderThan(now.minus(15, ChronoUnit.DAYS));
            lastPurgeDate = today;
        } catch (Throwable t) {
            diagnostics.accept("[ctx-optimizer] metrics purge error: " + t.getMessage());
        }
    }

    private static int countLines(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }
}
