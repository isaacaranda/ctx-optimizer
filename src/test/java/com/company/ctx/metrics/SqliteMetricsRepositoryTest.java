package com.company.ctx.metrics;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.assertThat;

class SqliteMetricsRepositoryTest {

    @TempDir
    Path tempDir;

    SqliteMetricsRepository repository;
    Instant now;

    @BeforeEach
    void setUp() throws Exception {
        Path dbPath = tempDir.resolve("test-metrics.db");
        repository = new SqliteMetricsRepository(dbPath);
        now = Instant.now();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (repository != null) {
            repository.close();
        }
    }

    @Test
    void aggregateTotalsAcrossAllSessions() {
        repository.record(new OptimizationMetric(now, "s1", "GitDiffOptimizer", 1000, 250, 100, 30));
        repository.record(new OptimizationMetric(now, "s2", "LogOptimizer", 500, 100, 50, 10));

        GainSummary summary = repository.summary(now.minus(15, DAYS), null);

        assertThat(summary.savedBytes()).isEqualTo(1150); // (1000-250) + (500-100)
        assertThat(summary.commandCount()).isEqualTo(2);
        assertThat(summary.originalBytes()).isEqualTo(1500);
        assertThat(summary.optimizedBytes()).isEqualTo(350);
    }

    @Test
    void filterBySessionId() {
        repository.record(new OptimizationMetric(now, "s1", "GitDiffOptimizer", 1000, 250, 100, 30));
        repository.record(new OptimizationMetric(now, "s2", "LogOptimizer", 500, 100, 50, 10));

        GainSummary summary = repository.summary(now.minus(15, DAYS), "s1");

        assertThat(summary.commandCount()).isOne();
        assertThat(summary.savedBytes()).isEqualTo(750); // 1000 - 250
    }

    @Test
    void dailyGroupingByLocalDate() {
        Instant twoDaysAgo = now.minus(2, DAYS);
        repository.record(new OptimizationMetric(now, "s1", "GitDiffOptimizer", 1000, 250, 100, 30));
        repository.record(new OptimizationMetric(twoDaysAgo, "s2", "LogOptimizer", 500, 100, 50, 10));

        List<DailyGain> daily = repository.daily(now.minus(15, DAYS));

        assertThat(daily).hasSize(2);
        assertThat(daily).allSatisfy(d -> assertThat(d.savedBytes()).isGreaterThan(0));
        assertThat(daily).allSatisfy(d -> assertThat(d.date()).isNotNull());
    }

    @Test
    void recentEventsDoNotContainCommandContent() {
        repository.record(new OptimizationMetric(now, "s1", "GitDiffOptimizer", 1000, 250, 100, 30));
        repository.record(new OptimizationMetric(now, "s2", "LogOptimizer", 500, 100, 50, 10));

        List<OptimizationMetric> recent = repository.recent(now.minus(15, DAYS), 10);

        assertThat(recent).hasSize(2);
        // Only metrics data is stored — no command text, paths, or secrets
        assertThat(recent).allSatisfy(m -> {
            assertThat(m.sessionId()).isNotBlank();
            assertThat(m.optimizer()).isNotBlank();
            assertThat(m.originalBytes()).isGreaterThan(0);
            assertThat(m.occurredAt()).isNotNull();
        });
    }

    @Test
    void purgeDeletesOnlyEventsOlderThan15Days() {
        Instant old = now.minus(20, DAYS);
        Instant recent = now.minus(5, DAYS);
        repository.record(new OptimizationMetric(old, "s-old", "GitDiffOptimizer", 1000, 250, 100, 30));
        repository.record(new OptimizationMetric(recent, "s-recent", "LogOptimizer", 500, 100, 50, 10));

        repository.purgeOlderThan(now.minus(15, DAYS));

        List<OptimizationMetric> remaining = repository.recent(now.minus(30, DAYS), 100);
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).sessionId()).isEqualTo("s-recent");
    }

    @Test
    void savedBytesUsesMaxZero() {
        // optimizedBytes > originalBytes — negative gain must floor to 0
        repository.record(new OptimizationMetric(now, "s1", "GitDiffOptimizer", 100, 500, 10, 50));

        GainSummary summary = repository.summary(now.minus(15, DAYS), null);

        assertThat(summary.savedBytes()).isEqualTo(0); // MAX(100-500, 0) = 0
        assertThat(summary.commandCount()).isOne();
    }

    @Test
    void summaryReturnsZeroWhenNoData() {
        GainSummary summary = repository.summary(now.minus(15, DAYS), null);

        assertThat(summary.commandCount()).isZero();
        assertThat(summary.savedBytes()).isZero();
        assertThat(summary.originalBytes()).isZero();
        assertThat(summary.optimizedBytes()).isZero();
    }

    @Test
    void recentLimitIsRespected() {
        for (int i = 0; i < 5; i++) {
            repository.record(new OptimizationMetric(now, "s" + i, "GitDiffOptimizer", 1000, 250, 100, 30));
        }

        List<OptimizationMetric> recent = repository.recent(now.minus(15, DAYS), 3);

        assertThat(recent).hasSize(3);
    }
}
