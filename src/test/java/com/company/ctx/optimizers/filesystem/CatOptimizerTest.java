package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CatOptimizerTest {
    private final CatOptimizer optimizer = new CatOptimizer();

    @Test
    void supportsCatType() {
        assertThat(optimizer.supports(input("cat pom.xml", ""))).isTrue();
        assertThat(optimizer.supports(input("find .", "", InputType.FIND))).isFalse();
    }

    @Test
    void smallFilePassesThroughUnchanged() {
        String content = """
                line 1
                line 2
                line 3
                """;

        var result = optimizer.optimize(input("cat file.txt", content));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = combined(result);
        assertThat(combined).contains("line 1");
        assertThat(combined).contains("line 2");
        assertThat(combined).contains("line 3");
    }

    @Test
    void largeFileTruncatedWithHeadAndTail() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 500; i++) {
            sb.append("line ").append(i).append(": some content here\n");
        }

        var result = optimizer.optimize(input("cat bigfile.txt", sb.toString()));

        String combined = combined(result);
        // First 30 lines kept
        assertThat(combined).contains("line 1: some content here");
        assertThat(combined).contains("line 30: some content here");
        assertThat(combined).doesNotContain("line 31: some content here");
        // Last 10 lines kept
        assertThat(combined).contains("line 491: some content here");
        assertThat(combined).contains("line 500: some content here");
        // Omission notice
        assertThat(combined).containsPattern("\\d+ lines omitted");
    }

    @Test
    void jsonContentFormattedAndTruncated() {
        StringBuilder sb = new StringBuilder("{\n");
        for (int i = 1; i <= 80; i++) {
            sb.append("  \"key").append(i).append("\": \"value").append(i).append("\",\n");
        }
        sb.append("  \"last\": \"value\"\n}\n");

        var result = optimizer.optimize(input("cat config.json", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("key1");
        assertThat(combined).containsPattern("\\d+ lines omitted|more lines");
    }

    @Test
    void binaryContentDetectedAndReplaced() {
        // Build content with null bytes (binary signal)
        StringBuilder sb = new StringBuilder("normal text line\n");
        sb.append("another line\n");
        // Add null bytes
        sb.append('\0').append('\0').append('\0').append("binary garbage\n");

        var result = optimizer.optimize(input("cat binary.bin", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("binary file");
    }

    @Test
    void summaryContainsLineCountAndSize() {
        String content = "line 1\nline 2\nline 3\n";

        var result = optimizer.optimize(input("cat file.txt", content));

        String summary = String.join("\n", result.summary());
        assertThat(summary).containsPattern("\\d+ lines");
    }

    @Test
    void statusIsAlwaysSuccess() {
        assertThat(optimizer.optimize(input("cat file.txt", "")).status())
                .isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void largeTextFileCompressesSignificantly() {
        // 500 lines of content
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 500; i++) {
            sb.append("2026-06-29 INFO  Processing request ").append(i).append(": details here\n");
        }
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("cat application.log", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 500 lines → 42 output (30 head + 10 tail + 1 omission + 1 summary): at least 10x compression
        assertThat(outputLines).isLessThan(inputLines / 10);

        String combined = combined(result);
        // First and last lines preserved
        assertThat(combined).contains("Processing request 1:");
        assertThat(combined).contains("Processing request 500:");
        assertThat(combined).containsPattern("\\d+ lines omitted");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("cat file.txt", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.CAT);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
