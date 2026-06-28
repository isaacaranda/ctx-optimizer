package com.company.ctx.core;

public record Finding(
        Severity severity,
        String type,
        String message,
        String file,
        Integer line,
        String evidence
) {
}
