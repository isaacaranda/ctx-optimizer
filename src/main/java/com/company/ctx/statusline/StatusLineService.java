package com.company.ctx.statusline;

import com.company.ctx.metrics.GainSummary;
import com.company.ctx.metrics.MetricsRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Renders CTX optimization savings as a Claude Code status-line entry.
 *
 * <p>Design constraints:
 * <ul>
 *   <li>{@link #render(String)} never throws — all failures return at minimum the CTX line.</li>
 *   <li>Byte sizes use 1 000-based KB with {@link Locale#ROOT} and 1 decimal place.</li>
 *   <li>The 15-day look-back window is derived from the injected {@link Clock}.</li>
 *   <li>Recursion guard: if the incoming JSON contains the CTX marker field, the delegate
 *       is skipped and an empty string is returned to prevent double-appending.</li>
 * </ul>
 * </p>
 */
public final class StatusLineService {

    /** JSON field used to detect (and prevent) recursive invocations. */
    static final String CTX_MARKER_FIELD = "_ctxStatusLine";

    private static final int WINDOW_DAYS = 15;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final MetricsRepository repository;
    private final Clock clock;
    private final StatusLineDelegate delegate;

    public StatusLineService(MetricsRepository repository, Clock clock, StatusLineDelegate delegate) {
        this.repository = repository;
        this.clock = clock;
        this.delegate = delegate;
    }

    /**
     * Renders one or two display lines for Claude Code's status bar.
     *
     * <p>Never throws — on any unexpected failure, returns at minimum the CTX line.</p>
     *
     * @param claudeSessionJson raw JSON string received from Claude Code on stdin
     * @return display line(s); never {@code null}
     */
    public String render(String claudeSessionJson) {
        try {
            return doRender(claudeSessionJson);
        } catch (Exception e) {
            return "CTX | sin comandos optimizados";
        }
    }

    private String doRender(String claudeSessionJson) {
        // Parse incoming JSON (tolerate malformed input)
        JsonNode node;
        try {
            JsonNode parsed = MAPPER.readTree(claudeSessionJson);
            node = (parsed != null && !parsed.isNull()) ? parsed : MAPPER.createObjectNode();
        } catch (Exception e) {
            node = MAPPER.createObjectNode();
        }

        // Recursion guard: if our marker is already present, return empty string.
        // The outer invocation will output its own CTX line — no double-appending.
        if (node.has(CTX_MARKER_FIELD)) {
            return "";
        }

        // Extract session_id (null means "all sessions")
        String sessionId = node.path("session_id").asText(null);
        if (sessionId != null && sessionId.isBlank()) {
            sessionId = null;
        }

        // Query metrics for the 15-day window
        GainSummary summary;
        try {
            summary = repository.summary(
                    clock.instant().minus(WINDOW_DAYS, ChronoUnit.DAYS),
                    sessionId);
        } catch (Exception e) {
            summary = new GainSummary(0, 0, 0, 0);
        }

        // Build the CTX status line
        String ctxLine = buildCtxLine(summary);

        // Execute the delegate with marker-enriched JSON to prevent recursion
        String delegateOutput = "";
        try {
            String enrichedJson = enrichWithMarker(claudeSessionJson);
            String raw = delegate.execute(node, enrichedJson);
            delegateOutput = (raw != null) ? raw : "";
        } catch (Exception e) {
            delegateOutput = "";
        }

        // Compose final output: delegate line(s) above CTX line (or just CTX line)
        String trimmedDelegate = delegateOutput.stripTrailing();
        if (trimmedDelegate.isEmpty()) {
            return ctxLine;
        }
        return trimmedDelegate + "\n" + ctxLine;
    }

    private String buildCtxLine(GainSummary summary) {
        if (summary.commandCount() == 0) {
            return "CTX | sin comandos optimizados";
        }
        int pct = summary.originalBytes() > 0
                ? (int) (summary.savedBytes() * 100L / summary.originalBytes())
                : 0;
        return String.format(Locale.ROOT,
                "CTX | %d cmds | %s -> %s | ahorro %d%%",
                summary.commandCount(),
                toKB(summary.originalBytes()),
                toKB(summary.optimizedBytes()),
                pct);
    }

    private String enrichWithMarker(String stdinJson) {
        try {
            JsonNode parsed = MAPPER.readTree(stdinJson);
            if (parsed instanceof ObjectNode objectNode) {
                objectNode.put(CTX_MARKER_FIELD, true);
                return MAPPER.writeValueAsString(objectNode);
            }
        } catch (Exception ignored) {
        }
        return stdinJson;
    }

    /**
     * Formats bytes as 1 000-based KB with 1 decimal place and {@link Locale#ROOT}.
     * Package-visible for tests.
     */
    static String toKB(long bytes) {
        return String.format(Locale.ROOT, "%.1f KB", bytes / 1000.0);
    }
}
