package com.company.ctx.metrics;

import java.time.LocalDate;

/**
 * Per-day rollup of optimization activity used to build history charts.
 */
public record DailyGain(
        LocalDate date,
        int commandCount,
        long savedBytes
) {}
