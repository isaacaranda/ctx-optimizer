package com.company.ctx.metrics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GainReportRendererTest {

    private static final Instant FIXED_NOW = Instant.parse("2024-06-15T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private StubMetricsRepository repo;
    private GainReportRenderer renderer;

    @BeforeEach
    void setUp() {
        repo = new StubMetricsRepository();
        renderer = new GainReportRenderer(repo, FIXED_CLOCK);
    }

    @Test
    void summaryTextIncludesCommandCountOriginalOptimizedSavedAndPercent() {
        // commandCount=42, savedBytes=940_000, originalBytes=1_230_000, optimizedBytes=290_000
        repo.stubSummary = new GainSummary(42, 940_000, 1_230_000, 290_000);

        String output = renderer.summary(null, false);

        assertThat(output).contains("42");
        assertThat(output).contains("1.23 MB");   // originalBytes
        assertThat(output).contains("290.0 KB");  // optimizedBytes
        assertThat(output).contains("940.0 KB");  // savedBytes
        assertThat(output).contains("76%");        // savedBytes/originalBytes percent
    }

    @Test
    void summaryTextUsesLocaleRootDecimalSeparator() {
        // commandCount=1, savedBytes=1500, originalBytes=3000, optimizedBytes=1500
        repo.stubSummary = new GainSummary(1, 1500, 3000, 1500);

        String output = renderer.summary(null, false);

        // Locale.ROOT mandates dot as decimal separator (not comma)
        assertThat(output).contains("3.0 KB");
        assertThat(output).contains("1.5 KB");
    }

    @Test
    void summaryTextContainsHeader() {
        repo.stubSummary = new GainSummary(0, 0, 0, 0);

        String output = renderer.summary(null, false);

        assertThat(output).contains("CTX Optimizer");
        assertThat(output).contains("15 days");
    }

    @Test
    void summaryJsonHasStableFieldNames() throws Exception {
        repo.stubSummary = new GainSummary(42, 940_000, 1_230_000, 290_000);

        String json = renderer.summary(null, true);
        JsonNode node = new ObjectMapper().readTree(json);

        assertThat(node.has("commandCount")).isTrue();
        assertThat(node.has("originalBytes")).isTrue();
        assertThat(node.has("optimizedBytes")).isTrue();
        assertThat(node.has("savedBytes")).isTrue();
        assertThat(node.has("savedPercent")).isTrue();
        assertThat(node.get("commandCount").asInt()).isEqualTo(42);
        assertThat(node.get("originalBytes").asLong()).isEqualTo(1_230_000);
        assertThat(node.get("optimizedBytes").asLong()).isEqualTo(290_000);
        assertThat(node.get("savedBytes").asLong()).isEqualTo(940_000);
        assertThat(node.get("savedPercent").asInt()).isEqualTo(76);
    }

    @Test
    void summaryUsesInjectedClockFor15DayWindow() {
        repo.stubSummary = new GainSummary(0, 0, 0, 0);

        renderer.summary(null, false);

        assertThat(repo.lastSincePassed).isEqualTo(FIXED_NOW.minus(15, ChronoUnit.DAYS));
    }

    @Test
    void summaryPassesSessionIdToRepository() {
        repo.stubSummary = new GainSummary(5, 100, 200, 100);

        renderer.summary("my-session", false);

        assertThat(repo.lastSessionIdPassed).isEqualTo("my-session");
    }

    @Test
    void savedPercentIsZeroWhenNoOriginalBytes() {
        repo.stubSummary = new GainSummary(0, 0, 0, 0);

        String text = renderer.summary(null, false);
        assertThat(text).contains("(0%)");

        String json = renderer.summary(null, true);
        assertThat(json).contains("\"savedPercent\":0");
    }

    @Test
    void dailyJsonReturnsListWithDateCommandCountAndSavedBytes() throws Exception {
        repo.stubDaily = List.of(
                new DailyGain(LocalDate.of(2024, 6, 15), 5, 12_345),
                new DailyGain(LocalDate.of(2024, 6, 14), 3, 6_789)
        );

        String json = renderer.daily(true);
        JsonNode array = new ObjectMapper().readTree(json);

        assertThat(array.isArray()).isTrue();
        assertThat(array).hasSize(2);
        assertThat(array.get(0).get("date").asText()).isEqualTo("2024-06-15");
        assertThat(array.get(0).get("commandCount").asInt()).isEqualTo(5);
        assertThat(array.get(0).get("savedBytes").asLong()).isEqualTo(12_345);
    }

    @Test
    void dailyTextContainsHeaderAndRows() {
        repo.stubDaily = List.of(
                new DailyGain(LocalDate.of(2024, 6, 15), 5, 12_345)
        );

        String output = renderer.daily(false);

        assertThat(output).contains("CTX Optimizer");
        assertThat(output).contains("2024-06-15");
        assertThat(output).contains("12.3 KB");
    }

    @Test
    void dailyUsesInjectedClock() {
        repo.stubDaily = List.of();

        renderer.daily(false);

        assertThat(repo.lastSincePassed).isEqualTo(FIXED_NOW.minus(15, ChronoUnit.DAYS));
    }

    @Test
    void historyJsonIncludesMetricFieldsWithoutCommandContent() throws Exception {
        repo.stubHistory = List.of(
                new OptimizationMetric(FIXED_NOW, "session-abc", "GitDiffOptimizer", 1000, 250, 100, 30)
        );

        String json = renderer.history(true);
        JsonNode array = new ObjectMapper().readTree(json);

        assertThat(array.isArray()).isTrue();
        JsonNode entry = array.get(0);
        assertThat(entry.has("occurredAt")).isTrue();
        assertThat(entry.has("sessionId")).isTrue();
        assertThat(entry.has("optimizer")).isTrue();
        assertThat(entry.has("originalBytes")).isTrue();
        assertThat(entry.has("optimizedBytes")).isTrue();
        assertThat(entry.has("originalLines")).isTrue();
        assertThat(entry.has("optimizedLines")).isTrue();
        // Must not contain command text, paths, or secrets
        assertThat(entry.has("command")).isFalse();
        assertThat(entry.has("commandText")).isFalse();
        assertThat(entry.has("path")).isFalse();
        assertThat(entry.get("optimizer").asText()).isEqualTo("GitDiffOptimizer");
        assertThat(entry.get("originalBytes").asLong()).isEqualTo(1000);
    }

    @Test
    void historyUsesInjectedClock() {
        repo.stubHistory = List.of();

        renderer.history(false);

        assertThat(repo.lastSincePassed).isEqualTo(FIXED_NOW.minus(15, ChronoUnit.DAYS));
    }

    @Test
    void formatBytesUsesKilobytesWithLocaleRoot() {
        // KB = 1_000, MB = 1_000_000 (not KiB/MiB)
        assertThat(GainReportRenderer.formatBytes(0)).isEqualTo("0 B");
        assertThat(GainReportRenderer.formatBytes(999)).isEqualTo("999 B");
        assertThat(GainReportRenderer.formatBytes(1_000)).isEqualTo("1.0 KB");
        assertThat(GainReportRenderer.formatBytes(1_500)).isEqualTo("1.5 KB");
        assertThat(GainReportRenderer.formatBytes(999_999)).isEqualTo("1000.0 KB");
        assertThat(GainReportRenderer.formatBytes(1_000_000)).isEqualTo("1.00 MB");
        assertThat(GainReportRenderer.formatBytes(1_500_000)).isEqualTo("1.50 MB");
        assertThat(GainReportRenderer.formatBytes(1_230_000)).isEqualTo("1.23 MB");
    }

    // -------------------------------------------------------------------------
    // Stub MetricsRepository
    // -------------------------------------------------------------------------

    static class StubMetricsRepository implements MetricsRepository {
        GainSummary stubSummary = new GainSummary(0, 0, 0, 0);
        List<DailyGain> stubDaily = List.of();
        List<OptimizationMetric> stubHistory = List.of();
        Instant lastSincePassed;
        String lastSessionIdPassed;

        @Override
        public void record(OptimizationMetric metric) {}

        @Override
        public GainSummary summary(Instant since, String sessionId) {
            lastSincePassed = since;
            lastSessionIdPassed = sessionId;
            return stubSummary;
        }

        @Override
        public List<DailyGain> daily(Instant since) {
            lastSincePassed = since;
            return stubDaily;
        }

        @Override
        public List<OptimizationMetric> recent(Instant since, int limit) {
            lastSincePassed = since;
            return stubHistory;
        }

        @Override
        public void purgeOlderThan(Instant cutoff) {}
    }
}
