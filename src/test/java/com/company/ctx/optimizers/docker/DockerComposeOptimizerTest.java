package com.company.ctx.optimizers.docker;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DockerComposeOptimizerTest {
    private final DockerComposeOptimizer optimizer = new DockerComposeOptimizer();

    @Test
    void supportsDockerComposeType() {
        assertThat(optimizer.supports(input("", InputType.DOCKER_COMPOSE))).isTrue();
        assertThat(optimizer.supports(input("", InputType.GRADLE))).isFalse();
    }

    @Test
    void verboseInfoLinesRemovedStartupKept() {
        String output = """
                [+] Running 2/2
                 ✔ Container myapp-db-1   Started
                 ✔ Container myapp-api-1  Started
                myapp-api-1  | 2024-01-15 INFO  o.s.b.SpringApplication : Starting...
                myapp-api-1  | 2024-01-15 INFO  o.s.b.SpringApplication : No active profile
                myapp-api-1  | 2024-01-15 INFO  o.s.b.w.t.TomcatWebServer : Tomcat started on port 8080
                myapp-db-1   | 2024-01-15 LOG   database system is ready to accept connections
                """;
        var result = optimizer.optimize(input(output, InputType.DOCKER_COMPOSE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("Tomcat started on port 8080");
        assertThat(combined).doesNotContain("No active profile");
        assertThat(combined).doesNotContain("Starting...");
    }

    @Test
    void errorLinesAreKept() {
        String output = """
                myapp-api-1  | 2024-01-15 ERROR c.e.Service : Failed to connect to cache
                myapp-api-1  | 2024-01-15 INFO  c.e.Service : Retrying...
                myapp-api-1  | 2024-01-15 WARN  c.e.Service : Cache unavailable, using fallback
                """;
        var result = optimizer.optimize(input(output, InputType.DOCKER_COMPOSE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("Failed to connect to cache");
        assertThat(combined).contains("Cache unavailable, using fallback");
        assertThat(combined).doesNotContain("Retrying...");
    }

    @Test
    void ansiCodesAreStripped() {
        String output = "[32m[+] Running 1/1[0m\n[32m ✔ Container app  Started[0m\n";
        var result = optimizer.optimize(input(output, InputType.DOCKER_COMPOSE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("[32m").doesNotContain("[0m");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.DOCKER_COMPOSE))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("docker compose up", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
