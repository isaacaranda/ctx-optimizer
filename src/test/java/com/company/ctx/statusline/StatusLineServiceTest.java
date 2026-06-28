package com.company.ctx.statusline;

import com.company.ctx.metrics.DailyGain;
import com.company.ctx.metrics.GainSummary;
import com.company.ctx.metrics.MetricsRepository;
import com.company.ctx.metrics.OptimizationMetric;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class StatusLineServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2024-06-15T12:00:00Z"), ZoneOffset.UTC);

    private static final String SESSION_JSON = """
            {"session_id":"test-session-1"}""";

    // -------------------------------------------------------------------------
    // Empty / no-data session
    // -------------------------------------------------------------------------

    @Test
    void emptySessionReturnsNoCommandsMessage() {
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(0, 0, 0, 0)), FIXED_CLOCK, (node, json) -> "");

        String result = service.render(SESSION_JSON);

        assertThat(result).isEqualTo("CTX | sin comandos optimizados");
    }

    @Test
    void emptySessionWithDelegateOutputPrependsDelegate() {
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(0, 0, 0, 0)), FIXED_CLOCK,
                (node, json) -> "[Opus] project | context 32%");

        String result = service.render(SESSION_JSON);
        String[] lines = result.split("\n");

        assertThat(lines).hasSize(2);
        assertThat(lines[0]).isEqualTo("[Opus] project | context 32%");
        assertThat(lines[1]).isEqualTo("CTX | sin comandos optimizados");
    }

    // -------------------------------------------------------------------------
    // Populated session — two-line composition
    // -------------------------------------------------------------------------

    @Test
    void populatedSessionReturnsTwoLineComposition() {
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(14, 142_000, 184_000, 42_000)), FIXED_CLOCK,
                (node, json) -> "[Opus] project | context 32%");

        String result = service.render(SESSION_JSON);

        assertThat(result).startsWith("[Opus] project | context 32%");
        assertThat(result).contains("\n");
        assertThat(result).contains("CTX | 14 cmds | 184.0 KB -> 42.0 KB | ahorro 77%");
    }

    @Test
    void exactTwoLineFormatWithCorrectKBAndPercent() {
        // saved = 142 000 B, original = 184 000 B → pct = 142000*100/184000 = 77
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(14, 142_000, 184_000, 42_000)), FIXED_CLOCK,
                (node, json) -> "[Opus] project | context 32%");

        String result = service.render(SESSION_JSON);
        String[] lines = result.split("\n");

        assertThat(lines).hasSize(2);
        assertThat(lines[0]).isEqualTo("[Opus] project | context 32%");
        assertThat(lines[1]).isEqualTo("CTX | 14 cmds | 184.0 KB -> 42.0 KB | ahorro 77%");
    }

    @Test
    void ctxLineOnlyWhenDelegateReturnsEmpty() {
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(5, 50_000, 100_000, 50_000)), FIXED_CLOCK,
                (node, json) -> "");

        String result = service.render(SESSION_JSON);

        assertThat(result).isEqualTo("CTX | 5 cmds | 100.0 KB -> 50.0 KB | ahorro 50%");
    }

    // -------------------------------------------------------------------------
    // Delegate failure isolation
    // -------------------------------------------------------------------------

    @Test
    void delegateFailureStillReturnsCTXLine() {
        StatusLineDelegate failingDelegate = (node, json) -> {
            throw new RuntimeException("delegate process failed");
        };
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(5, 50_000, 100_000, 50_000)), FIXED_CLOCK, failingDelegate);

        // Must not throw
        String result = service.render(SESSION_JSON);

        assertThat(result).contains("CTX |");
        assertThat(result).contains("5 cmds");
    }

    @Test
    void delegateFailureWithNoDataReturnsNoCommandsMessage() {
        StatusLineDelegate failingDelegate = (node, json) -> {
            throw new RuntimeException("simulated failure");
        };
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(0, 0, 0, 0)), FIXED_CLOCK, failingDelegate);

        String result = service.render(SESSION_JSON);

        assertThat(result).isEqualTo("CTX | sin comandos optimizados");
    }

    // -------------------------------------------------------------------------
    // Malformed stdin
    // -------------------------------------------------------------------------

    @Test
    void malformedStdinHandledGracefully() {
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(0, 0, 0, 0)), FIXED_CLOCK, (node, json) -> "");

        // Must not throw
        String result = service.render("not valid json {{{");

        assertThat(result).isNotNull();
        assertThat(result).isNotEmpty();
        assertThat(result).contains("CTX |");
    }

    @Test
    void emptyStdinHandledGracefully() {
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(0, 0, 0, 0)), FIXED_CLOCK, (node, json) -> "");

        String result = service.render("");

        assertThat(result).isNotNull();
        assertThat(result).contains("CTX |");
    }

    @Test
    void nullSessionIdInJsonTreatedAsAllSessions() {
        AtomicReference<String> capturedSessionId = new AtomicReference<>("not-set");
        MetricsRepository repo = capturingRepo(capturedSessionId, new GainSummary(0, 0, 0, 0));
        StatusLineService service = new StatusLineService(repo, FIXED_CLOCK, (node, json) -> "");

        service.render("{\"other_field\":\"value\"}");

        assertThat(capturedSessionId.get()).isNull();
    }

    // -------------------------------------------------------------------------
    // Recursion rejection
    // -------------------------------------------------------------------------

    @Test
    void recursionMarkerCausesEarlyReturnWithoutCallingDelegate() {
        String markerJson = "{\"session_id\":\"test-session-1\",\"" + StatusLineService.CTX_MARKER_FIELD + "\":true}";
        AtomicBoolean delegateCalled = new AtomicBoolean(false);
        StatusLineDelegate trackingDelegate = (node, json) -> {
            delegateCalled.set(true);
            return "[Opus] project | context 32%";
        };
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(5, 50_000, 100_000, 50_000)), FIXED_CLOCK, trackingDelegate);

        String result = service.render(markerJson);

        // Delegate must NOT be called — recursion is broken
        assertThat(delegateCalled.get()).isFalse();
        // No double-appending: recursive call returns empty so the outer call outputs a single CTX line
        assertThat(result).isEmpty();
    }

    @Test
    void delegateReceivesMarkerEnrichedJson() {
        AtomicReference<String> capturedJson = new AtomicReference<>();
        StatusLineDelegate capturingDelegate = (node, json) -> {
            capturedJson.set(json);
            return "";
        };
        StatusLineService service = new StatusLineService(
                stubRepo(new GainSummary(0, 0, 0, 0)), FIXED_CLOCK, capturingDelegate);

        service.render(SESSION_JSON);

        assertThat(capturedJson.get()).contains(StatusLineService.CTX_MARKER_FIELD);
    }

    // -------------------------------------------------------------------------
    // 15-day window from injected clock
    // -------------------------------------------------------------------------

    @Test
    void queryUses15DayWindowFromInjectedClock() {
        AtomicReference<Instant> capturedSince = new AtomicReference<>();
        MetricsRepository repo = new MetricsRepository() {
            @Override public void record(OptimizationMetric m) {}
            @Override
            public GainSummary summary(Instant since, String sessionId) {
                capturedSince.set(since);
                return new GainSummary(0, 0, 0, 0);
            }
            @Override public List<DailyGain> daily(Instant since) { return List.of(); }
            @Override public List<OptimizationMetric> recent(Instant since, int limit) { return List.of(); }
            @Override public void purgeOlderThan(Instant cutoff) {}
        };
        StatusLineService service = new StatusLineService(repo, FIXED_CLOCK, (node, json) -> "");

        service.render(SESSION_JSON);

        assertThat(capturedSince.get())
                .isEqualTo(FIXED_CLOCK.instant().minus(15, ChronoUnit.DAYS));
    }

    // -------------------------------------------------------------------------
    // Session ID extraction
    // -------------------------------------------------------------------------

    @Test
    void sessionIdIsExtractedAndPassedToRepository() {
        AtomicReference<String> capturedSessionId = new AtomicReference<>("not-set");
        MetricsRepository repo = capturingRepo(capturedSessionId, new GainSummary(0, 0, 0, 0));
        StatusLineService service = new StatusLineService(repo, FIXED_CLOCK, (node, json) -> "");

        service.render("{\"session_id\":\"my-special-session\"}");

        assertThat(capturedSessionId.get()).isEqualTo("my-special-session");
    }

    // -------------------------------------------------------------------------
    // Byte formatting (unit tests for toKB helper)
    // -------------------------------------------------------------------------

    @Test
    void toKBFormatsWithOneDecimalPlace() {
        assertThat(StatusLineService.toKB(184_000)).isEqualTo("184.0 KB");
        assertThat(StatusLineService.toKB(42_000)).isEqualTo("42.0 KB");
        assertThat(StatusLineService.toKB(42_300)).isEqualTo("42.3 KB");
        assertThat(StatusLineService.toKB(0)).isEqualTo("0.0 KB");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static MetricsRepository stubRepo(GainSummary summary) {
        return new MetricsRepository() {
            @Override public void record(OptimizationMetric m) {}
            @Override
            public GainSummary summary(Instant since, String sessionId) { return summary; }
            @Override public List<DailyGain> daily(Instant since) { return List.of(); }
            @Override public List<OptimizationMetric> recent(Instant since, int limit) { return List.of(); }
            @Override public void purgeOlderThan(Instant cutoff) {}
        };
    }

    private static MetricsRepository capturingRepo(AtomicReference<String> capturedSessionId, GainSummary summary) {
        return new MetricsRepository() {
            @Override public void record(OptimizationMetric m) {}
            @Override
            public GainSummary summary(Instant since, String sessionId) {
                capturedSessionId.set(sessionId);
                return summary;
            }
            @Override public List<DailyGain> daily(Instant since) { return List.of(); }
            @Override public List<OptimizationMetric> recent(Instant since, int limit) { return List.of(); }
            @Override public void purgeOlderThan(Instant cutoff) {}
        };
    }
}
