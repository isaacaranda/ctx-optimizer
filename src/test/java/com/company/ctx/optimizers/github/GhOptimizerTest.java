package com.company.ctx.optimizers.github;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GhOptimizerTest {
    private final GhOptimizer optimizer = new GhOptimizer();

    @Test
    void supportsGhCliType() {
        assertThat(optimizer.supports(input("gh pr list", ""))).isTrue();
        assertThat(optimizer.supports(input("curl -s url", "", InputType.CURL))).isFalse();
    }

    @Test
    void prListDropsUrlsAndAddsCount() {
        String output = """
                #42\tAdd GradleOptimizer\tOPEN\tisaac\thttps://github.com/org/repo/pull/42
                #41\tFix metrics recording\tMERGED\tisaac\thttps://github.com/org/repo/pull/41
                #40\tInitial implementation\tMERGED\tisaac\thttps://github.com/org/repo/pull/40
                """;
        var result = optimizer.optimize(input("gh pr list", output));

        String combined = combined(result);
        assertThat(combined).contains("#42");
        assertThat(combined).contains("Add GradleOptimizer");
        assertThat(combined).contains("OPEN");
        assertThat(combined).doesNotContain("https://github.com");
        assertThat(combined).contains("3");
    }

    @Test
    void runListKeepsStatusAndDropsUrls() {
        String output = """
                STATUS\tTITLE\t\tWORKFLOW\tBRANCH\t\tEVENT\tID\t\tELAPSED\tAGE
                ✓\tci / build\tMaven Build\tfeature/gradle\tpush\t1234567890\t1m30s\t2h
                ✗\tci / build\tMaven Build\tfeature/old\tpush\t1234567891\t2m10s\t1d
                """;
        var result = optimizer.optimize(input("gh run list", output));

        String combined = combined(result);
        assertThat(combined).contains("✓");
        assertThat(combined).contains("✗");
        assertThat(combined).contains("feature/gradle");
        assertThat(combined).contains("1m30s");
        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
    }

    @Test
    void runViewKeepsOnlyFailedSteps() {
        String output = """
                ✗ main Maven Build · 1234567891
                Triggered via push about 1 day ago

                JOBS
                ✗ build (2m10s)
                  ✓ Checkout code (5s)
                  ✓ Set up JDK (10s)
                  ✗ Run tests (45s)
                    Process completed with exit code 1.
                    Error: Tests failed

                ANNOTATIONS
                build: Run tests: Process completed with exit code 1.
                """;
        var result = optimizer.optimize(input("gh run view 1234567891", output));

        String combined = combined(result);
        assertThat(combined).contains("✗ build");
        assertThat(combined).contains("✗ Run tests");
        assertThat(combined).contains("Process completed with exit code 1");
        assertThat(combined).doesNotContain("✓ Checkout code");
        assertThat(combined).doesNotContain("✓ Set up JDK");
    }

    @Test
    void unknownSubcommandPassesThrough() {
        String output = "gh: authenticated as isaac\n";
        var result = optimizer.optimize(input("gh auth status", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("gh: authenticated as isaac");
    }

    @Test
    void issueViewKeepsBodyFirst20LinesAndLast2Comments() {
        String bodyLine = "This is a body line about the issue.\n";
        StringBuilder sb = new StringBuilder("title: Fix auth bug\nstate: OPEN\nauthor: isaac\n\n");
        for (int i = 0; i < 25; i++) sb.append(bodyLine);
        sb.append("-- Comment 1 --\nOld comment, should be excluded.\n");
        sb.append("-- Comment 2 --\nSecond comment text.\n");
        sb.append("-- Comment 3 --\nThird (second-to-last) comment.\n");
        sb.append("-- Comment 4 --\nFourth (last) comment.\n");

        var result = optimizer.optimize(input("gh issue view 1", sb.toString()));

        String combined = combined(result);
        assertThat(combined).contains("Fix auth bug");
        assertThat(combined).contains("more lines");  // body truncated at 20
        assertThat(combined).contains("Comment 3");   // second-to-last kept
        assertThat(combined).contains("Comment 4");   // last kept
        assertThat(combined).doesNotContain("Old comment, should be excluded");
    }

    @Test
    void largeIssueBodyWithManyCommentsCompressesSignificantlyWhilePreservingSignal() {
        // 3 headers + 80 body lines + 8 comments × 20 lines = ~243 input lines
        StringBuilder sb = new StringBuilder();
        sb.append("title: Fix critical payment bug\n");
        sb.append("state: OPEN\n");
        sb.append("author: alice\n\n");
        for (int i = 1; i <= 80; i++) {
            sb.append("Body line ").append(i).append(": detailed description of the payment issue.\n");
        }
        for (int c = 1; c <= 8; c++) {
            sb.append("-- Comment ").append(c).append(" --\n");
            for (int l = 1; l <= 20; l++) {
                sb.append("Comment ").append(c).append(" line ").append(l).append(": some review text.\n");
            }
        }

        int inputLines = (int) sb.toString().lines().count();
        var result = optimizer.optimize(input("gh issue view 42", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // ~243 lines → ~38 lines: at least 5x compression
        assertThat(outputLines).isLessThan(inputLines / 5);

        // Key signals preserved
        String combined = combined(result);
        assertThat(combined).contains("Fix critical payment bug");
        assertThat(combined).contains("OPEN");
        assertThat(combined).contains("Body line 1");      // first body line kept
        assertThat(combined).contains("more lines");       // body truncated
        assertThat(combined).contains("Comment 7");        // second-to-last kept
        assertThat(combined).contains("Comment 8");        // last kept

        // Early comments removed
        assertThat(combined).doesNotContain("Comment 1 line 1");
        assertThat(combined).doesNotContain("Comment 3 line 1");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("gh pr list", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.GH_CLI);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        List<String> args = List.of(command.split("\\s+"));
        return new OptimizationInput(command, args, content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
