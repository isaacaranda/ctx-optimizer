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

class FindOptimizerTest {
    private final FindOptimizer optimizer = new FindOptimizer();

    @Test
    void supportsFindType() {
        assertThat(optimizer.supports(input("find . -name \"*.java\"", ""))).isTrue();
        assertThat(optimizer.supports(input("cat file.txt", "", InputType.CAT))).isFalse();
    }

    @Test
    void fewResultsListedIndividually() {
        String output = """
                ./src/main/java/App.java
                ./src/test/java/AppTest.java
                ./src/main/java/Util.java
                """;

        var result = optimizer.optimize(input("find . -name \"*.java\"", output));

        String combined = combined(result);
        assertThat(combined).contains("App.java");
        assertThat(combined).contains("AppTest.java");
        assertThat(combined).contains("Util.java");
        assertThat(combined).contains("3");
    }

    @Test
    void manyResultsGroupedByDirectory() {
        StringBuilder sb = new StringBuilder();
        // 5 files in src/main/java/com/company/ctx/core/
        for (int i = 1; i <= 5; i++) {
            sb.append("./src/main/java/com/company/ctx/core/Type").append(i).append(".java\n");
        }
        // 12 files in src/main/java/com/company/ctx/optimizers/
        for (int i = 1; i <= 12; i++) {
            sb.append("./src/main/java/com/company/ctx/optimizers/Opt").append(i).append(".java\n");
        }
        // 8 files in src/test/java/
        for (int i = 1; i <= 8; i++) {
            sb.append("./src/test/java/Test").append(i).append(".java\n");
        }

        var result = optimizer.optimize(input("find . -name \"*.java\"", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("5 files");
        assertThat(combined).contains("12 files");
        assertThat(combined).contains("8 files");
        assertThat(combined).contains("Total: 25 files");
        // Individual file names not shown when grouped
        assertThat(combined).doesNotContain("Type1.java");
    }

    @Test
    void permissionDeniedCausesFailedStatus() {
        String output = """
                find: '/etc/ssl/private': Permission denied
                ./usr/bin/openssl
                """;

        var result = optimizer.optimize(input("find / -name openssl", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("Permission denied");
    }

    @Test
    void moreDirectoriesCapAt30Groups() {
        StringBuilder sb = new StringBuilder();
        // 35 different directories × 2 files each = 70 files
        for (int d = 1; d <= 35; d++) {
            for (int f = 1; f <= 2; f++) {
                sb.append("./dir").append(d).append("/file").append(f).append(".txt\n");
            }
        }

        var result = optimizer.optimize(input("find . -name \"*.txt\"", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("Total: 70 files");
        // Cap notice present
        assertThat(combined).containsPattern("more director");
    }

    @Test
    void largeResultSetCompressesSignificantly() {
        // 25 dirs × 4 files = 100 files = 100 input lines
        StringBuilder sb = new StringBuilder();
        for (int d = 1; d <= 25; d++) {
            for (int f = 1; f <= 4; f++) {
                sb.append("./src/package").append(d).append("/File").append(f).append(".java\n");
            }
        }
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("find . -name \"*.java\"", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 100 lines → ~27 lines (25 groups + summary + total): at least 3x compression
        assertThat(outputLines).isLessThan(inputLines / 3);
        assertThat(combined(result)).contains("Total: 100 files");
        assertThat(combined(result)).contains("package1");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("find .", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.FIND);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
