package com.company.ctx.core;

import java.util.Locale;

public final class TextRenderer {
    public String render(OptimizationResult result) {
        StringBuilder builder = new StringBuilder();
        builder.append("[").append(result.optimizerName()).append("]\n\n");
        builder.append("Status:\n- ").append(result.status()).append("\n\n");
        appendSection(builder, "Summary", result.summary());
        appendSection(builder, "Findings", result.findings().stream()
                .map(finding -> finding.severity() + " " + finding.type() + ": " + finding.message())
                .toList());
        appendSection(builder, "Details", result.details());
        builder.append("Stats:\n");
        builder.append("- Original lines: ").append(result.originalLines()).append("\n");
        builder.append("- Optimized content lines: ").append(result.optimizedLines()).append("\n");
        builder.append("- Reduction: ").append(String.format(Locale.ROOT, "%.2f", result.reductionPercentage())).append("%\n\n");
        builder.append("Raw:\n- Use --raw to view full output\n");
        return builder.toString();
    }

    private void appendSection(StringBuilder builder, String title, java.util.List<String> lines) {
        builder.append(title).append(":\n");
        if (lines == null || lines.isEmpty()) {
            builder.append("- None\n\n");
            return;
        }
        for (String line : lines) {
            builder.append("- ").append(line).append("\n");
        }
        builder.append("\n");
    }
}
