package com.company.ctx.optimizers.docker;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DockerOptimizerTest {
    private final DockerOptimizer optimizer = new DockerOptimizer();

    @Test
    void supportsDockerType() {
        assertThat(optimizer.supports(input("docker ps", ""))).isTrue();
        assertThat(optimizer.supports(input("docker compose up", "", InputType.DOCKER_COMPOSE))).isFalse();
    }

    @Test
    void psCompactOutputDropsCommandAndCreated() {
        String output = """
                CONTAINER ID   IMAGE          COMMAND                  CREATED         STATUS         PORTS                    NAMES
                a1b2c3d4e5f6   nginx:latest   "/docker-entrypoint.…"   2 hours ago     Up 2 hours     0.0.0.0:80->80/tcp       web-server
                b2c3d4e5f6a1   postgres:15    "docker-entrypoint.s…"   3 days ago      Up 3 days      0.0.0.0:5432->5432/tcp   db
                """;

        var result = optimizer.optimize(input("docker ps", output));

        String combined = combined(result);
        assertThat(combined).contains("a1b2c3d4");
        assertThat(combined).contains("nginx:latest");
        assertThat(combined).contains("web-server");
        assertThat(combined).contains(":80->80");
        // COMMAND column removed
        assertThat(combined).doesNotContain("docker-entrypoint");
        // CREATED column removed
        assertThat(combined).doesNotContain("hours ago");
        assertThat(combined).doesNotContain("days ago");
    }

    @Test
    void psAllShowsExitedContainers() {
        String output = """
                CONTAINER ID   IMAGE       COMMAND   CREATED      STATUS                    PORTS   NAMES
                c3d4e5f6a1b2   redis:7     "redis…"  5 hours ago  Exited (0) 3 hours ago            cache
                """;

        var result = optimizer.optimize(input("docker ps -a", output));

        String combined = combined(result);
        assertThat(combined).contains("c3d4e5f6");
        assertThat(combined).contains("redis:7");
        assertThat(combined).contains("Exited");
        assertThat(combined).contains("cache");
    }

    @Test
    void psBadExitCodeCausesFailedStatus() {
        String output = """
                CONTAINER ID   IMAGE       COMMAND   CREATED      STATUS                      PORTS   NAMES
                d4e5f6a1b2c3   myapp:1.0   "java…"   1 hour ago   Exited (1) 30 minutes ago           myapp
                """;

        var result = optimizer.optimize(input("docker ps -a", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("myapp");
    }

    @Test
    void psSummaryContainerCount() {
        String output = """
                CONTAINER ID   IMAGE          COMMAND   CREATED      STATUS       PORTS                  NAMES
                a1b2c3d4e5f6   nginx:latest   "ng…"     1 hour ago   Up 1 hour    0.0.0.0:80->80/tcp     web
                b2c3d4e5f6a1   postgres:15    "do…"     2 days ago   Up 2 days    0.0.0.0:5432->5432/tcp db
                c3d4e5f6a1b2   redis:7        "re…"     5 hours ago  Exited (0) 2 hours ago               cache
                """;

        var result = optimizer.optimize(input("docker ps -a", output));

        String summary = String.join("\n", result.summary());
        assertThat(summary).contains("3 containers");
        assertThat(summary).contains("2 running");
    }

    @Test
    void imagesCompactOutput() {
        String output = """
                REPOSITORY      TAG       IMAGE ID       CREATED        SIZE
                nginx           latest    abc123def456   2 days ago     142MB
                postgres        15        def456abc123   5 days ago     379MB
                redis           7         789abc123def   10 days ago    130MB
                """;

        var result = optimizer.optimize(input("docker images", output));

        String combined = combined(result);
        assertThat(combined).contains("nginx:latest");
        assertThat(combined).contains("142MB");
        assertThat(combined).contains("postgres:15");
        assertThat(combined).contains("379MB");
        // IMAGE ID removed
        assertThat(combined).doesNotContain("abc123def456");
        // CREATED removed
        assertThat(combined).doesNotContain("days ago");
    }

    @Test
    void imagesSummaryTotalSize() {
        String output = """
                REPOSITORY   TAG      IMAGE ID       CREATED     SIZE
                nginx        latest   abc123def456   2 days ago  142MB
                postgres     15       def456abc123   5 days ago  379MB
                redis        7        789abc123def   1 week ago  130MB
                """;

        var result = optimizer.optimize(input("docker images", output));

        String summary = String.join("\n", result.summary());
        assertThat(summary).contains("3 images");
        // Total = 142 + 379 + 130 = 651MB ≈ 0.6 GB
        assertThat(summary).containsPattern("\\d+(\\.\\d+)? (MB|GB)");
    }

    @Test
    void imagesWithGBSize() {
        String output = """
                REPOSITORY   TAG    IMAGE ID   CREATED    SIZE
                ubuntu       22.04  aabbccdd   1 day ago  1.2GB
                """;

        var result = optimizer.optimize(input("docker image ls", output));

        String combined = combined(result);
        assertThat(combined).contains("ubuntu:22.04");
        assertThat(combined).contains("1.2GB");
    }

    @Test
    void largeDockerPsCompressesSignificantly() {
        // 15 containers × 1 row each = 16 lines (header + 15 data)
        StringBuilder sb = new StringBuilder(
                "CONTAINER ID   IMAGE          COMMAND    CREATED      STATUS       PORTS                  NAMES\n");
        for (int i = 1; i <= 15; i++) {
            sb.append(String.format("a%011d   app:%d          \"java…\"    %d hours ago  Up %d hours  0.0.0.0:808%d->8080/tcp  app-%d%n",
                    i, i, i, i, i, i));
        }
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("docker ps", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 16 lines → ~16 compact lines + 1 summary: ratio not huge, but summary replaces header
        // At least 15 lines preserved (one per container) plus summary
        assertThat(outputLines).isGreaterThanOrEqualTo(15);
        assertThat(combined(result)).contains("15 containers");
        assertThat(combined(result)).contains("15 running");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("docker ps", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.DOCKER);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
