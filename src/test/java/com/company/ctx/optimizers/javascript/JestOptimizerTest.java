package com.company.ctx.optimizers.javascript;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class JestOptimizerTest {
    private final JestOptimizer optimizer = new JestOptimizer();

    @Test
    void supportsJestType() {
        assertThat(optimizer.supports(input("", InputType.JEST))).isTrue();
        assertThat(optimizer.supports(input("", InputType.TSC))).isFalse();
    }

    @Test
    void allPassingShowsOnlyTotals() {
        String output = """
                 PASS  src/utils/format.test.ts
                  ✓ formats bytes correctly (5 ms)
                  ✓ handles zero (1 ms)
                Test Suites: 1 passed, 1 total
                Tests:       2 passed, 2 total
                Time:        1.234 s
                """;
        var result = optimizer.optimize(input(output, InputType.JEST));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("2 passed");
        assertThat(combined).doesNotContain("✓ formats");
    }

    @Test
    void failedTestIncludesNameAndFirstFrames() {
        String output = """
                 FAIL  src/components/Button.test.tsx
                  ✓ renders correctly (3 ms)
                  ✗ calls onClick when clicked (12 ms)

                  ● Button › calls onClick when clicked

                    Expected: true
                    Received: false

                      at Object.<anonymous> (src/components/Button.test.tsx:23:5)
                      at Promise.then.completed (node_modules/jest-circus/runner.js:276:28)
                      at node_modules/jest-circus/runner.js:180:2

                Test Suites: 1 failed, 1 total
                Tests:       1 failed, 1 passed, 2 total
                Time:        2.5 s
                """;
        var result = optimizer.optimize(input(output, InputType.JEST));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("● Button › calls onClick when clicked");
        assertThat(combined).contains("Button.test.tsx:23");
        assertThat(combined).doesNotContain("jest-circus");
        assertThat(combined).doesNotContain("✓ renders correctly");
    }

    @Test
    void coverageTableIsRemoved() {
        String output = """
                 PASS  src/utils/format.test.ts
                ----------|---------|----------|---------|---------|
                File      | % Stmts | % Branch | % Funcs | % Lines |
                ----------|---------|----------|---------|---------|
                All files |     100 |      100 |     100 |     100 |
                ----------|---------|----------|---------|---------|
                Tests:    1 passed, 1 total
                Time:     0.5 s
                """;
        var result = optimizer.optimize(input(output, InputType.JEST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("% Stmts");
        assertThat(combined).doesNotContain("-------");
        assertThat(combined).contains("1 passed");
        assertThat(combined).contains("0.5 s");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.JEST))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("jest", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
