package com.company.ctx.metrics;

import java.time.Instant;
import java.util.List;

/**
 * Persistence contract for optimization metrics.
 *
 * <p>Implementations must never throw unchecked exceptions that bubble up to
 * the caller — metrics failures must not block or alter Claude hook output.</p>
 */
public interface MetricsRepository {

    /**
     * Persists a single optimization event.  Silently swallows any storage
     * failure so the hook pipeline is never interrupted.
     */
    void record(OptimizationMetric metric);

    /**
     * Returns aggregate totals for events that occurred on or after {@code since}.
     *
     * @param since     start of the query window (inclusive)
     * @param sessionId when non-null, restrict to this session; null means all sessions
     */
    GainSummary summary(Instant since, String sessionId);

    /**
     * Returns per-day rollups, newest first, for events that occurred on or
     * after {@code since}.
     */
    List<DailyGain> daily(Instant since);

    /**
     * Returns up to {@code limit} events that occurred on or after {@code since},
     * newest first.  Only numeric measurements and optimizer name are returned —
     * no command text, paths, or secrets.
     */
    List<OptimizationMetric> recent(Instant since, int limit);

    /**
     * Deletes all events whose {@code occurredAt} is strictly before
     * {@code cutoff}.  Events on or after {@code cutoff} are kept.
     */
    void purgeOlderThan(Instant cutoff);
}
