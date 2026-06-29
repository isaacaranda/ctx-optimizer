package com.company.ctx.optimizers.kubectl;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KubectlOptimizerTest {
    private final KubectlOptimizer optimizer = new KubectlOptimizer();

    @Test
    void supportsKubectlType() {
        assertThat(optimizer.supports(input("kubectl get pods", ""))).isTrue();
        assertThat(optimizer.supports(input("docker ps", "", InputType.DOCKER))).isFalse();
    }

    @Test
    void getPodsKeepsTableAndAddsSummary() {
        String output = """
                NAME                     READY   STATUS    RESTARTS   AGE
                web-7d9f8c-xyz           1/1     Running   0          2d
                db-6b5f7-abc             1/1     Running   0          5d
                cache-5c4d-def           0/1     Pending   0          1h
                """;

        var result = optimizer.optimize(input("kubectl get pods", output));

        String combined = combined(result);
        assertThat(combined).contains("web-7d9f8c-xyz");
        assertThat(combined).contains("Running");
        assertThat(combined).contains("Pending");
        // Summary
        assertThat(combined).containsPattern("\\d+/\\d+ pods ready|\\d+ pods");
    }

    @Test
    void getPodsFailsOnCrashLoopBackOff() {
        String output = """
                NAME            READY   STATUS             RESTARTS   AGE
                web-7d9f8c-xyz  1/1     Running            0          2d
                app-broken-123  0/1     CrashLoopBackOff   5          10m
                """;

        var result = optimizer.optimize(input("kubectl get pods", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("CrashLoopBackOff");
    }

    @Test
    void getPodsFailsOnImagePullBackOff() {
        String output = """
                NAME        READY   STATUS             RESTARTS   AGE
                broken-pod  0/1     ImagePullBackOff   0          5m
                """;

        var result = optimizer.optimize(input("kubectl get pods", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
    }

    @Test
    void logsDeduplicatesRepeatedLines() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            sb.append("2026-06-29T10:00:0").append(i % 10).append("Z INFO  Heartbeat check OK\n");
        }
        sb.append("2026-06-29T10:00:30Z ERROR Failed to connect to DB\n");
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("kubectl logs my-pod", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        String combined = combined(result);
        assertThat(combined).contains("Failed to connect to DB");
        assertThat(combined).contains("Heartbeat check OK");
        // Deduplicated: 30 identical INFO lines → 1 line + count
        assertThat(outputLines).isLessThan(inputLines / 5);
    }

    @Test
    void describeKeepsStatusAndLastEvents() {
        String output = """
                Name:         web-7d9f8c-xyz
                Namespace:    default
                Labels:       app=web
                              version=1.0
                Annotations:  deployment.kubernetes.io/revision: 3
                Status:       Running
                IP:           10.244.0.5
                Events:
                  Type     Reason          Age   From     Message
                  ----     ------          ---   ----     -------
                  Normal   Scheduled       5d    default  Successfully assigned
                  Normal   Pulled          5d    kubelet  Pulled image
                  Normal   Created         5d    kubelet  Created container
                  Normal   Started         5d    kubelet  Started container
                  Warning  BackOff         2h    kubelet  Back-off restarting failed container
                  Normal   Pulling         1h    kubelet  Pulling image
                  Warning  Failed          1h    kubelet  Failed to pull image
                  Normal   BackOff         30m   kubelet  Back-off
                  Warning  OOMKill         10m   kubelet  OOM killed
                  Normal   Started         5m    kubelet  Started container
                  Normal   Ready           1m    kubelet  Container ready
                """;

        var result = optimizer.optimize(input("kubectl describe pod web-7d9f8c-xyz", output));

        String combined = combined(result);
        // Status section kept
        assertThat(combined).contains("Status:");
        assertThat(combined).contains("Running");
        // Events section: last 10 events kept
        assertThat(combined).contains("Events:");
        assertThat(combined).contains("Container ready");
        // Labels and Annotations stripped
        assertThat(combined).doesNotContain("Labels:");
        assertThat(combined).doesNotContain("Annotations:");
    }

    @Test
    void unknownSubcommandPassesThroughWithSuccess() {
        String output = "Kubernetes control plane is running at https://127.0.0.1:6443\n";
        var result = optimizer.optimize(input("kubectl cluster-info", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("Kubernetes control plane");
    }

    @Test
    void logsCompressesSignificantlyWhilePreservingKeySignals() {
        // 50 identical INFO lines + 1 ERROR = 51 input lines
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            sb.append("2026-06-29T10:00:").append(String.format("%02d", i)).append("Z INFO  Health check passed\n");
        }
        sb.append("2026-06-29T10:00:50Z ERROR Connection refused\n");
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("kubectl logs my-pod", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        assertThat(outputLines).isLessThan(inputLines / 10);
        String combined = combined(result);
        assertThat(combined).contains("Connection refused");
        assertThat(combined).contains("Health check passed");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("kubectl get pods", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.KUBECTL);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
