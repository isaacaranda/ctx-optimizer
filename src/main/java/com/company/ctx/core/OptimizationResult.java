package com.company.ctx.core;

import java.util.List;

public record OptimizationResult(
        String optimizerName,
        OptimizationStatus status,
        List<String> summary,
        List<String> details,
        String rawPreview,
        int originalLines,
        int optimizedLines,
        long originalBytes,
        long optimizedBytes,
        List<Finding> findings,
        List<String> warnings,
        boolean truncated
) {
    public double reductionPercentage() {
        if (originalLines <= 0) {
            return 0.0;
        }
        double reduction = Math.max(0.0, ((double) originalLines - optimizedLines) / originalLines * 100.0);
        return Math.round(reduction * 100.0) / 100.0;
    }
}
