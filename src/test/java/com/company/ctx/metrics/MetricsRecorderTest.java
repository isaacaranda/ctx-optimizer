package com.company.ctx.metrics;

import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class MetricsRecorderTest {

    // ---------------------------------------------------------------
    // Stubs
    // ---------------------------------------------------------------

    private static final class CapturingRepository implements MetricsRepository {
        final List<OptimizationMetric> saved = new ArrayList<>();
        int purgeCallCount = 0;
        Instant lastPurgeCutoff = null;

        @Override
        public void record(OptimizationMetric metric) {
            saved.add(metric);
        }

        @Override
        public GainSummary summary(Instant since, String sessionId) {
            return new GainSummary(0, 0, 0, 0);
        }

        @Override
        public List<DailyGain> daily(Instant since) {
            return List.of();
        }

        @Override
        public List<OptimizationMetric> recent(Instant since, int limit) {
            return List.of();
        }

        @Override
        public void purgeOlderThan(Instant cutoff) {
            purgeCallCount++;
            lastPurgeCutoff = cutoff;
        }
    }

    /** Always throws on record() to verify failure isolation. */
    private static final class FailingRepository implements MetricsRepository {
        @Override
        public void record(OptimizationMetric metric) {
            throw new RuntimeException("simulated DB failure");
        }

        @Override
        public GainSummary summary(Instant since, String sessionId) {
            return new GainSummary(0, 0, 0, 0);
        }

        @Override
        public List<DailyGain> daily(Instant since) {
            return List.of();
        }

        @Override
        public List<OptimizationMetric> recent(Instant since, int limit) {
            return List.of();
        }

        @Override
        public void purgeOlderThan(Instant cutoff) {
        }
    }

    /** Clock whose instant can be advanced between calls for throttle testing. */
    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant initial) {
            this.instant = initial;
        }

        void set(Instant next) {
            this.instant = next;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    // ---------------------------------------------------------------
    // Helper
    // ---------------------------------------------------------------

    private static OptimizationResult result(String optimizerName) {
        return new OptimizationResult(optimizerName, OptimizationStatus.SUCCESS,
                List.of(), List.of(), "", 10, 5, 1000, 500, List.of(), List.of(), false);
    }

    // ---------------------------------------------------------------
    // Tests: byte measurement
    // ---------------------------------------------------------------

    @Test
    void utf8ByteCountUsedNotCharCount() {
        // "á" = 2 UTF-8 bytes, "β" = 2 UTF-8 bytes, each "\n" = 1 byte → 6 bytes total
        CapturingRepository repo = new CapturingRepository();
        MetricsRecorder recorder = new MetricsRecorder(repo, Clock.systemUTC(), s -> {});

        recorder.record("session-1", result("GitOptimizer"), "á\nβ\n", "resumen\n");

        assertThat(repo.saved).hasSize(1);
        OptimizationMetric saved = repo.saved.get(0);
        assertThat(saved.originalBytes()).isEqualTo("á\nβ\n".getBytes(UTF_8).length);
        assertThat(saved.optimizedBytes()).isEqualTo("resumen\n".getBytes(UTF_8).length);
    }

    // ---------------------------------------------------------------
    // Tests: line counting
    // ---------------------------------------------------------------

    @Test
    void lineCountsMeasuredByNewlineCharacters() {
        CapturingRepository repo = new CapturingRepository();
        MetricsRecorder recorder = new MetricsRecorder(repo, Clock.systemUTC(), s -> {});

        // 3 '\n' characters → 3 lines
        recorder.record("session-1", result("Git"), "line1\nline2\nline3\n", "one\n");

        OptimizationMetric saved = repo.saved.get(0);
        assertThat(saved.originalLines()).isEqualTo(3);
        assertThat(saved.optimizedLines()).isEqualTo(1);
    }

    @Test
    void emptyPayloadYieldsZeroLines() {
        CapturingRepository repo = new CapturingRepository();
        MetricsRecorder recorder = new MetricsRecorder(repo, Clock.systemUTC(), s -> {});

        recorder.record("s1", result("Git"), "", "");

        OptimizationMetric saved = repo.saved.get(0);
        assertThat(saved.originalLines()).isZero();
        assertThat(saved.optimizedLines()).isZero();
    }

    // ---------------------------------------------------------------
    // Tests: field propagation
    // ---------------------------------------------------------------

    @Test
    void sessionIdPropagatedToMetric() {
        CapturingRepository repo = new CapturingRepository();
        MetricsRecorder recorder = new MetricsRecorder(repo, Clock.systemUTC(), s -> {});

        recorder.record("my-session-42", result("Git"), "a\n", "b\n");

        assertThat(repo.saved.get(0).sessionId()).isEqualTo("my-session-42");
    }

    @Test
    void optimizerNameTakenFromResult() {
        CapturingRepository repo = new CapturingRepository();
        MetricsRecorder recorder = new MetricsRecorder(repo, Clock.systemUTC(), s -> {});

        recorder.record("s1", result("MavenOptimizer"), "a\n", "b\n");

        assertThat(repo.saved.get(0).optimizer()).isEqualTo("MavenOptimizer");
    }

    // ---------------------------------------------------------------
    // Tests: daily purge throttle
    // ---------------------------------------------------------------

    @Test
    void dailyPurgeRunsOnFirstCallThenSkipsUntilDayChanges() {
        CapturingRepository repo = new CapturingRepository();
        MutableClock clock = new MutableClock(Instant.parse("2024-01-15T10:00:00Z"));
        MetricsRecorder recorder = new MetricsRecorder(repo, clock, s -> {});

        // First call → purge runs (new day seen for the first time)
        recorder.record("s1", result("Git"), "a\n", "b\n");
        assertThat(repo.purgeCallCount).isEqualTo(1);

        // Same calendar day → purge does NOT run again
        recorder.record("s1", result("Git"), "c\n", "d\n");
        assertThat(repo.purgeCallCount).isEqualTo(1);

        // Advance to next UTC calendar day → purge runs again
        clock.set(Instant.parse("2024-01-16T10:00:00Z"));
        recorder.record("s1", result("Git"), "e\n", "f\n");
        assertThat(repo.purgeCallCount).isEqualTo(2);
    }

    @Test
    void purgeWindowIsExactly15Days() {
        CapturingRepository repo = new CapturingRepository();
        Instant now = Instant.parse("2024-01-15T10:00:00Z");
        MetricsRecorder recorder = new MetricsRecorder(repo, Clock.fixed(now, ZoneOffset.UTC), s -> {});

        recorder.record("s1", result("Git"), "a\n", "b\n");

        Instant expectedCutoff = now.minus(15, java.time.temporal.ChronoUnit.DAYS);
        assertThat(repo.lastPurgeCutoff).isEqualTo(expectedCutoff);
    }

    // ---------------------------------------------------------------
    // Tests: failure isolation
    // ---------------------------------------------------------------

    @Test
    void repositoryFailureDoesNotPropagateException() {
        MetricsRecorder recorder = new MetricsRecorder(new FailingRepository(), Clock.systemUTC(), s -> {});

        // Must complete normally even though the repository always throws
        assertThatCode(() -> recorder.record("s1", result("Git"), "a\n", "b\n"))
                .doesNotThrowAnyException();
    }

    @Test
    void diagnosticMessageWrittenOnRepositoryFailure() {
        List<String> diagnostics = new ArrayList<>();
        MetricsRecorder recorder = new MetricsRecorder(
                new FailingRepository(), Clock.systemUTC(), diagnostics::add);

        recorder.record("s1", result("Git"), "a\n", "b\n");

        assertThat(diagnostics).isNotEmpty();
        assertThat(diagnostics.get(0)).isNotBlank();
    }
}
