package com.company.ctx.metrics;

/**
 * Aggregate metrics summary for a time window, optionally scoped to a single session.
 *
 * <p>{@code savedBytes} is always {@code >= 0} — computed as
 * {@code MAX(originalBytes - optimizedBytes, 0)} so expansions never produce
 * a negative figure.</p>
 */
public record GainSummary(
        int commandCount,
        long savedBytes,
        long originalBytes,
        long optimizedBytes
) {}
