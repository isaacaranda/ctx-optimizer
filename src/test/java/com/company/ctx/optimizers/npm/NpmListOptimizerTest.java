package com.company.ctx.optimizers.npm;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class NpmListOptimizerTest {
    private final NpmListOptimizer optimizer = new NpmListOptimizer();

    @Test
    void supportsNpmListType() {
        assertThat(optimizer.supports(input("", InputType.NPM_LIST))).isTrue();
        assertThat(optimizer.supports(input("", InputType.JEST))).isFalse();
    }

    @Test
    void transitiveDependenciesRemoved() {
        String output = """
                my-app@1.0.0
                ├── react@18.2.0
                │   ├── loose-envify@1.4.0
                │   │   └── js-tokens@4.0.0
                │   └── scheduler@0.23.0
                └── typescript@5.3.3
                """;
        var result = optimizer.optimize(input(output, InputType.NPM_LIST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("react@18.2.0");
        assertThat(combined).contains("typescript@5.3.3");
        assertThat(combined).doesNotContain("loose-envify");
        assertThat(combined).doesNotContain("js-tokens");
        assertThat(combined).doesNotContain("scheduler");
    }

    @Test
    void vulnerabilityWarningsKept() {
        String output = """
                my-app@1.0.0
                └── lodash@4.17.20
                npm warn EBADENGINE Unsupported engine
                npm warn found 1 high severity vulnerability
                npm fund  -- run npm fund for details
                """;
        var result = optimizer.optimize(input(output, InputType.NPM_LIST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("high severity vulnerability");
        assertThat(combined).doesNotContain("npm fund");
    }

    @Test
    void summaryLineAdded() {
        String output = """
                my-app@1.0.0
                ├── react@18.2.0
                │   └── scheduler@0.23.0
                └── typescript@5.3.3
                """;
        var result = optimizer.optimize(input(output, InputType.NPM_LIST));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("2 top-level packages");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.NPM_LIST))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("npm list", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
