package com.company.ctx.metrics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Renders optimization gain reports as human-readable text or JSON.
 *
 * <p>Design constraints:
 * <ul>
 *   <li>All byte sizes use 1 000-based units (KB, MB) with {@link Locale#ROOT} formatting
 *       so the decimal separator is always a dot and output is deterministic.</li>
 *   <li>The 15-day look-back window is derived from the injected {@link Clock} — never
 *       from {@link Instant#now()} — so callers can substitute a fixed clock in tests.</li>
 *   <li>No command text, file paths, prompts, code, output, or secrets are ever
 *       rendered — only numeric measurements and optimizer names.</li>
 * </ul>
 * </p>
 */
public final class GainReportRenderer {

    static final long KB = 1_000L;
    static final long MB = 1_000_000L;
    private static final int HISTORY_LIMIT = 50;
    private static final int WINDOW_DAYS = 15;

    private final MetricsRepository repo;
    private final Clock clock;
    private final ObjectMapper mapper;

    public GainReportRenderer(MetricsRepository repo, Clock clock) {
        this.repo = repo;
        this.clock = clock;
        this.mapper = new ObjectMapper();
    }

    /**
     * Returns the aggregate gain summary for the last 15 days, optionally filtered by session.
     *
     * @param sessionId if non-null, restrict to this session; null means all sessions
     * @param json      true for JSON output, false for text
     */
    public String summary(String sessionId, boolean json) {
        Instant since = clock.instant().minus(WINDOW_DAYS, ChronoUnit.DAYS);
        GainSummary s = repo.summary(since, sessionId);
        return json ? toJsonSummary(s) : toTextSummary(s);
    }

    /**
     * Returns the per-day gain breakdown for the last 15 days.
     *
     * @param json true for JSON output, false for text
     */
    public String daily(boolean json) {
        Instant since = clock.instant().minus(WINDOW_DAYS, ChronoUnit.DAYS);
        List<DailyGain> days = repo.daily(since);
        return json ? toJsonDaily(days) : toTextDaily(days);
    }

    /**
     * Returns the recent optimization event history for the last 15 days.
     * Only numeric measurements and optimizer names are included — never command text.
     *
     * @param json true for JSON output, false for text
     */
    public String history(boolean json) {
        Instant since = clock.instant().minus(WINDOW_DAYS, ChronoUnit.DAYS);
        List<OptimizationMetric> metrics = repo.recent(since, HISTORY_LIMIT);
        return json ? toJsonHistory(metrics) : toTextHistory(metrics);
    }

    // -------------------------------------------------------------------------
    // Text renderers
    // -------------------------------------------------------------------------

    private String toTextSummary(GainSummary s) {
        int pct = s.originalBytes() > 0
                ? (int) (s.savedBytes() * 100L / s.originalBytes())
                : 0;
        return "CTX Optimizer — last 15 days" + System.lineSeparator()
                + String.format(Locale.ROOT, "%-19s: %d%n", "Commands optimized", s.commandCount())
                + String.format(Locale.ROOT, "%-19s: %s%n", "Original size", formatBytes(s.originalBytes()))
                + String.format(Locale.ROOT, "%-19s: %s%n", "Optimized size", formatBytes(s.optimizedBytes()))
                + String.format(Locale.ROOT, "%-19s: %s (%d%%)", "Saved", formatBytes(s.savedBytes()), pct);
    }

    private String toTextDaily(List<DailyGain> days) {
        StringBuilder sb = new StringBuilder("CTX Optimizer — last 15 days").append(System.lineSeparator());
        if (days.isEmpty()) {
            sb.append("No data.");
            return sb.toString();
        }
        sb.append(String.format(Locale.ROOT, "%-12s  %-10s  %s%n", "Date", "Commands", "Saved"));
        for (DailyGain d : days) {
            sb.append(String.format(Locale.ROOT, "%-12s  %-10d  %s%n",
                    d.date(), d.commandCount(), formatBytes(d.savedBytes())));
        }
        return sb.toString().stripTrailing();
    }

    private String toTextHistory(List<OptimizationMetric> metrics) {
        StringBuilder sb = new StringBuilder("CTX Optimizer — last 15 days").append(System.lineSeparator());
        if (metrics.isEmpty()) {
            sb.append("No data.");
            return sb.toString();
        }
        for (OptimizationMetric m : metrics) {
            sb.append(String.format(Locale.ROOT,
                    "%s  %-30s  original=%s  optimized=%s%n",
                    m.occurredAt(), m.optimizer(),
                    formatBytes(m.originalBytes()), formatBytes(m.optimizedBytes())));
        }
        return sb.toString().stripTrailing();
    }

    // -------------------------------------------------------------------------
    // JSON renderers
    // -------------------------------------------------------------------------

    private String toJsonSummary(GainSummary s) {
        int pct = s.originalBytes() > 0
                ? (int) (s.savedBytes() * 100L / s.originalBytes())
                : 0;
        ObjectNode node = mapper.createObjectNode();
        node.put("commandCount", s.commandCount());
        node.put("originalBytes", s.originalBytes());
        node.put("optimizedBytes", s.optimizedBytes());
        node.put("savedBytes", s.savedBytes());
        node.put("savedPercent", pct);
        try {
            return mapper.writeValueAsString(node);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String toJsonDaily(List<DailyGain> days) {
        ArrayNode array = mapper.createArrayNode();
        for (DailyGain d : days) {
            ObjectNode node = mapper.createObjectNode();
            node.put("date", d.date().toString());
            node.put("commandCount", d.commandCount());
            node.put("savedBytes", d.savedBytes());
            array.add(node);
        }
        try {
            return mapper.writeValueAsString(array);
        } catch (Exception e) {
            return "[]";
        }
    }

    private String toJsonHistory(List<OptimizationMetric> metrics) {
        ArrayNode array = mapper.createArrayNode();
        for (OptimizationMetric m : metrics) {
            ObjectNode node = mapper.createObjectNode();
            node.put("occurredAt", m.occurredAt().toString());
            node.put("sessionId", m.sessionId());
            node.put("optimizer", m.optimizer());
            node.put("originalBytes", m.originalBytes());
            node.put("optimizedBytes", m.optimizedBytes());
            node.put("originalLines", m.originalLines());
            node.put("optimizedLines", m.optimizedLines());
            // No command text, file paths, or secrets — only numeric measurements and optimizer name
            array.add(node);
        }
        try {
            return mapper.writeValueAsString(array);
        } catch (Exception e) {
            return "[]";
        }
    }

    // -------------------------------------------------------------------------
    // Byte formatting (package-accessible for tests)
    // -------------------------------------------------------------------------

    /**
     * Formats a byte count using 1 000-based units (KB, MB) with {@link Locale#ROOT}.
     * The decimal separator is always a dot; output is deterministic across locales.
     */
    static String formatBytes(long bytes) {
        if (bytes >= MB) {
            return String.format(Locale.ROOT, "%.2f MB", (double) bytes / MB);
        } else if (bytes >= KB) {
            return String.format(Locale.ROOT, "%.1f KB", (double) bytes / KB);
        } else {
            return String.format(Locale.ROOT, "%d B", bytes);
        }
    }
}
