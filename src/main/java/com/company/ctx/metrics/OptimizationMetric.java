package com.company.ctx.metrics;

import java.time.Instant;

/**
 * An immutable snapshot of a single optimization event.
 *
 * <p>No command text, file paths, prompt content, code, output, secrets,
 * usernames, or hostnames are stored — only numeric measurements and the
 * name of the optimizer that was applied.</p>
 */
public record OptimizationMetric(
        Instant occurredAt,
        String sessionId,
        String optimizer,
        long originalBytes,
        long optimizedBytes,
        int originalLines,
        int optimizedLines
) {}
