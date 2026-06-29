package com.company.ctx.optimizers.git;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitLogOptimizerTest {
    private final GitLogOptimizer optimizer = new GitLogOptimizer();

    @Test
    void supportsGitLogType() {
        assertThat(optimizer.supports(input("git log", ""))).isTrue();
        assertThat(optimizer.supports(input("git diff", "", InputType.GIT_DIFF))).isFalse();
    }

    @Test
    void verboseLogCondensesToOneLinePerCommit() {
        String log = """
                commit abc1234567890abcdef1234567890abcdef123456
                Author: Isaac Aranda <i@example.com>
                Date:   Mon Jun 29 10:00:00 2026 -0400

                    feat: add LogOptimizer JSON support

                commit def5678901234567890abcdef1234567890abcde
                Author: Isaac Aranda <i@example.com>
                Date:   Sun Jun 28 09:00:00 2026 -0400

                    fix: mysql detection false positive

                """;

        var result = optimizer.optimize(input("git log", log));

        String combined = combined(result);
        assertThat(combined).contains("abc1234");
        assertThat(combined).contains("2026-06-29");
        assertThat(combined).contains("Isaac Aranda");
        assertThat(combined).contains("feat: add LogOptimizer JSON support");
        assertThat(combined).contains("def5678");
        assertThat(combined).contains("2026-06-28");
        assertThat(combined).contains("fix: mysql detection false positive");
        // Full hash must not appear
        assertThat(combined).doesNotContain("abc1234567890abcdef");
        // Email must not appear
        assertThat(combined).doesNotContain("i@example.com");
    }

    @Test
    void onelineFormatPassesThroughWithSummary() {
        String log = """
                abc1234 feat: add LogOptimizer JSON support
                def5678 fix: mysql detection false positive
                """;

        var result = optimizer.optimize(input("git log --oneline", log));

        String combined = combined(result);
        assertThat(combined).contains("abc1234");
        assertThat(combined).contains("feat: add LogOptimizer JSON support");
        assertThat(combined).contains("2 commits");
    }

    @Test
    void caps50CommitsAddsMoreNotice() {
        StringBuilder log = new StringBuilder();
        for (int i = 1; i <= 60; i++) {
            String hash = String.format("%040x", i);
            log.append("commit ").append(hash).append("\n");
            log.append("Author: Dev User <dev@example.com>\n");
            log.append("Date:   Mon Jun 01 10:00:00 2026 -0400\n\n");
            log.append("    fix: commit number ").append(i).append("\n\n");
        }

        var result = optimizer.optimize(input("git log", log.toString()));

        String combined = combined(result);
        assertThat(combined).contains("[... 10 more commits]");
        // Should show 50 commits
        long commitLines = combined.lines()
                .filter(l -> l.matches("\\w{7}\\s+\\d{4}-\\d{2}-\\d{2}.*"))
                .count();
        assertThat(commitLines).isEqualTo(50);
    }

    @Test
    void summaryContainsCommitCountAndDateRange() {
        String log = """
                commit abc1234567890abcdef1234567890abcdef123456
                Author: Isaac Aranda <i@example.com>
                Date:   Mon Jun 29 10:00:00 2026 -0400

                    feat: first

                commit def5678901234567890abcdef1234567890abcde
                Author: Isaac Aranda <i@example.com>
                Date:   Sun Jun 01 09:00:00 2026 -0400

                    fix: last

                """;

        var result = optimizer.optimize(input("git log", log));

        String summary = String.join("\n", result.summary());
        assertThat(summary).contains("2 commits");
        assertThat(summary).contains("2026-06-01");
        assertThat(summary).contains("2026-06-29");
    }

    @Test
    void statusIsAlwaysSuccess() {
        var result = optimizer.optimize(input("git log", ""));
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("git log", ""))).isNotNull();
    }

    @Test
    void largeLogCompressesSignificantlyWhilePreservingCommitSignals() {
        // 55 commits × 6 lines (commit + author + date + blank + subject + blank) = 330 input lines
        StringBuilder log = new StringBuilder();
        for (int i = 1; i <= 55; i++) {
            String hash = String.format("%040x", i);
            log.append("commit ").append(hash).append("\n");
            log.append("Author: Dev User <dev@example.com>\n");
            log.append("Date:   Mon Jun 0").append((i % 9) + 1).append(" 10:00:00 2026 -0400\n\n");
            log.append("    fix: commit number ").append(i).append("\n\n");
        }
        int inputLines = (int) log.toString().lines().count();

        var result = optimizer.optimize(input("git log", log.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 330 lines → ~52 output lines (50 commits + summary + cap notice): at least 5x compression
        assertThat(outputLines).isLessThan(inputLines / 5);

        String combined = combined(result);
        // First and last visible commits preserved
        assertThat(combined).contains("fix: commit number 1");
        assertThat(combined).contains("fix: commit number 50");
        // Cap notice present
        assertThat(combined).contains("more commits");
        // Summary with count
        assertThat(combined).contains("55 commits");
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.GIT_LOG);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
