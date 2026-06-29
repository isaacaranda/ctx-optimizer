package com.company.ctx.optimizers.lint;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class EslintOptimizerTest {
    private final EslintOptimizer optimizer = new EslintOptimizer();

    @Test
    void supportsEslintType() {
        assertThat(optimizer.supports(input("", InputType.ESLINT))).isTrue();
        assertThat(optimizer.supports(input("", InputType.CURL))).isFalse();
    }

    @Test
    void zeroProblemsReturnsSuccessMessage() {
        var result = optimizer.optimize(input("", InputType.ESLINT));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(String.join("\n", result.summary())).contains("0 ESLint problems");
    }

    @Test
    void errorsGroupedByFileWithCounts() {
        String output = """

                /app/src/components/Button.tsx
                  12:5   error    'onClick' is defined but never used  no-unused-vars
                  22:3   warning  Unexpected console statement          no-console

                /app/src/api/client.ts
                   8:1   error    Dependency cycle detected             import/no-cycle

                ✖ 3 problems (2 errors, 1 warning)
                """;
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = combined(result);
        assertThat(combined).contains("Button.tsx");
        assertThat(combined).contains("client.ts");
        assertThat(combined).contains("no-unused-vars");
        assertThat(combined).contains("import/no-cycle");
        assertThat(combined).contains("2 errors");
        assertThat(combined).doesNotContain("✖ 3 problems");
    }

    @Test
    void summaryShowsTopViolatedRules() {
        String output = """
                /app/src/Foo.tsx
                  1:1  error  'x' is not defined  no-undef
                  2:1  error  'y' is not defined  no-undef
                  3:1  error  'z' is not defined  no-undef

                ✖ 3 problems (3 errors, 0 warnings)
                """;
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        String combined = combined(result);
        assertThat(combined).contains("no-undef");
        assertThat(combined).contains("3");
    }

    @Test
    void warningsOnlyIsSuccess() {
        String output = """
                /app/src/Foo.tsx
                  1:1  warning  Unexpected console statement  no-console

                ✖ 1 problem (0 errors, 1 warning)
                """;
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void ansiCodesStripped() {
        String esc = String.valueOf((char) 27);
        String output = esc + "[4m/app/src/Foo.tsx" + esc + "[24m\n  1:1  error  bad code  no-undef\n" +
                         esc + "[31m" + esc + "[39m 1 problem\n";
        var result = optimizer.optimize(input(output, InputType.ESLINT));

        String combined = combined(result);
        assertThat(combined).doesNotContain("[4m");
        assertThat(combined).doesNotContain("[31m");
        assertThat(combined).contains("Foo.tsx");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.ESLINT))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("eslint src/", List.of("eslint", "src/"),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
