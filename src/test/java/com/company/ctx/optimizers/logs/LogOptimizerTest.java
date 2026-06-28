package com.company.ctx.optimizers.logs;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LogOptimizerTest {

    @Test
    void groupsLevelsAndRepeatedMessages() {
        String logs = """
                2026-01-01 10:00:01 INFO Starting app
                2026-01-01 10:00:10 ERROR Timeout connecting to Redis
                2026-01-01 10:00:11 ERROR Timeout connecting to Redis
                2026-01-01 10:00:12 WARN Retrying Redis connection
                """;

        var result = new LogOptimizer().optimize(input(logs));

        assertThat(result.summary()).contains("INFO: 1", "WARN: 1", "ERROR: 2");
        assertThat(result.details()).contains("Timeout connecting to Redis x2");
    }

    private OptimizationInput input(String content) {
        return new OptimizationInput("docker logs app", List.of(), content, "", Path.of("."), InputType.LOGS, Map.of());
    }
}
