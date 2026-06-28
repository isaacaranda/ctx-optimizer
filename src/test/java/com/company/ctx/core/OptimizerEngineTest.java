package com.company.ctx.core;

import com.company.ctx.optimizers.generic.GenericOptimizer;
import com.company.ctx.security.SecretRedactor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OptimizerEngineTest {

    @Test
    void usesGenericOptimizerWhenNoSpecificOptimizerSupportsInput() {
        OptimizerEngine engine = new OptimizerEngine(List.of(new GenericOptimizer()), new SecretRedactor());
        OptimizationInput input = new OptimizationInput(
                "cat",
                List.of("notes.txt"),
                "hello\nworld",
                "",
                Path.of("."),
                InputType.GENERIC,
                Map.of()
        );

        OptimizationResult result = engine.optimize(input);

        assertThat(result.optimizerName()).isEqualTo("GenericOptimizer");
        assertThat(result.summary()).contains("Original lines: 2");
    }

    @Test
    void redactsSecretsBeforeAndAfterOptimization() {
        OptimizerEngine engine = new OptimizerEngine(List.of(new GenericOptimizer()), new SecretRedactor());
        OptimizationInput input = new OptimizationInput(
                "cat",
                List.of("application.properties"),
                "spring.datasource.password=mysecret",
                "",
                Path.of("."),
                InputType.GENERIC,
                Map.of()
        );

        OptimizationResult result = engine.optimize(input);

        assertThat(result.rawPreview()).contains("[REDACTED]");
        assertThat(String.join("\n", result.details())).doesNotContain("mysecret");
    }
}
