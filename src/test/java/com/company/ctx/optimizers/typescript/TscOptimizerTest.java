package com.company.ctx.optimizers.typescript;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class TscOptimizerTest {
    private final TscOptimizer optimizer = new TscOptimizer();

    @Test
    void supportsTscType() {
        assertThat(optimizer.supports(input("", InputType.TSC))).isTrue();
        assertThat(optimizer.supports(input("", InputType.JEST))).isFalse();
    }

    @Test
    void zeroErrorsReturnsSuccessMessage() {
        var result = optimizer.optimize(input("", InputType.TSC));
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(String.join("\n", result.summary())).contains("0 TypeScript errors");
    }

    @Test
    void errorsGroupedByFile() {
        String output = """
                src/components/Button.tsx(14,7): error TS2345: Argument of type 'string' is not assignable to parameter of type 'number'.
                src/components/Button.tsx(22,3): error TS2554: Expected 2 arguments, but got 1.
                src/api/client.ts(8,1): error TS2307: Cannot find module './types' or its corresponding type declarations.
                Found 3 errors in 2 files.
                """;
        var result = optimizer.optimize(input(output, InputType.TSC));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("3 errors");
        assertThat(combined).contains("2 files");
        assertThat(combined).contains("Button.tsx(14,7)");
        assertThat(combined).contains("client.ts(8,1)");
        assertThat(combined).doesNotContain("Found 3 errors");
    }

    @Test
    void moreThanThreeErrorsPerFileShowsEllipsis() {
        String output = """
                src/Foo.tsx(1,1): error TS1001: error one.
                src/Foo.tsx(2,1): error TS1002: error two.
                src/Foo.tsx(3,1): error TS1003: error three.
                src/Foo.tsx(4,1): error TS1004: error four.
                Found 4 errors in 1 file.
                """;
        var result = optimizer.optimize(input(output, InputType.TSC));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("1 more");
        // Only 3 actual error lines shown
        long errorLines = (result.summary().stream().filter(l -> l.contains("TS10")).count()
                + result.details().stream().filter(l -> l.contains("TS10")).count());
        assertThat(errorLines).isEqualTo(3);
    }

    @Test
    void longLinesAreTruncatedAt120Chars() {
        String longMessage = "A".repeat(200);
        String output = "src/Foo.tsx(1,1): error TS9999: " + longMessage + "\nFound 1 error.\n";
        var result = optimizer.optimize(input(output, InputType.TSC));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        boolean hasTruncatedLine = combined.lines().anyMatch(s -> s.contains("…") && s.length() <= 125);
        assertThat(hasTruncatedLine).isTrue(); // 120 + "…" + some slack
    }

    @Test
    void emptyOutputIsSuccess() {
        var result = optimizer.optimize(input("", InputType.TSC));
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("tsc --noEmit", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
