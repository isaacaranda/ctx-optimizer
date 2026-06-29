package com.company.ctx.optimizers.http;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class CurlOptimizerTest {
    private final CurlOptimizer optimizer = new CurlOptimizer();

    @Test
    void supportsCurlType() {
        assertThat(optimizer.supports(input("", InputType.CURL))).isTrue();
        assertThat(optimizer.supports(input("", InputType.GREP))).isFalse();
    }

    @Test
    void jsonResponseKeepsStatusAndRelevantHeaders() {
        String output = """
                HTTP/2 200
                content-type: application/json
                content-length: 42
                date: Sat, 28 Jun 2026 00:00:00 GMT
                server: nginx
                cache-control: no-cache
                x-request-id: abc-123

                {"id": 42, "name": "Isaac"}
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = combined(result);
        assertThat(combined).contains("HTTP/2 200");
        assertThat(combined).contains("content-type: application/json");
        assertThat(combined).contains("x-request-id: abc-123");
        assertThat(combined).contains("{\"id\": 42");
        assertThat(combined).doesNotContain("date: Sat");
        assertThat(combined).doesNotContain("server: nginx");
        assertThat(combined).doesNotContain("cache-control");
    }

    @Test
    void htmlResponseReplacedWithByteCount() {
        String output = """
                HTTP/2 200
                content-type: text/html; charset=utf-8

                <!DOCTYPE html><html><body><h1>Hello</h1></body></html>
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        String combined = combined(result);
        assertThat(combined).contains("HTTP/2 200");
        assertThat(combined).contains("HTML/text response");
        assertThat(combined).doesNotContain("<!DOCTYPE");
    }

    @Test
    void status4xxIsFailure() {
        String output = """
                HTTP/1.1 404 Not Found
                content-type: application/json

                {"error": "not found"}
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("HTTP/1.1 404");
    }

    @Test
    void curlProgressLinesRemoved() {
        String output = """
                  % Total    % Received % Xferd  Average Speed   Time
                  0     0    0     0    0     0      0      0 --:--:--
                HTTP/2 200
                content-type: application/json

                {"ok": true}
                """;
        var result = optimizer.optimize(input(output, InputType.CURL));

        String combined = combined(result);
        assertThat(combined).doesNotContain("% Total");
        assertThat(combined).doesNotContain("Xferd");
        assertThat(combined).contains("HTTP/2 200");
    }

    @Test
    void jsonBodyTruncatedAt50Lines() {
        StringBuilder body = new StringBuilder("HTTP/2 200\ncontent-type: application/json\n\n[\n");
        for (int i = 0; i < 60; i++) body.append("  {\"id\": ").append(i).append("},\n");
        body.append("]\n");
        var result = optimizer.optimize(input(body.toString(), InputType.CURL));

        String combined = combined(result);
        assertThat(combined).contains("more lines");
    }

    @Test
    void largeVerboseResponseCompressesSignificantlyWhilePreservingSignal() {
        // 20 curl verbose lines + 15 noise headers + 300 JSON body lines = ~336 input lines
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 20; i++) {
            sb.append("* curl verbose line ").append(i).append("\n");
        }
        sb.append("HTTP/2 200\n");
        sb.append("content-type: application/json\n");
        sb.append("x-request-id: req-abc-789\n");
        sb.append("date: Sun, 29 Jun 2026 00:00:00 GMT\n");
        sb.append("server: nginx/1.25.0\n");
        sb.append("cache-control: no-cache, no-store\n");
        sb.append("vary: Accept-Encoding\n");
        sb.append("etag: \"abc123\"\n");
        sb.append("x-powered-by: Express\n");
        sb.append("x-frame-options: DENY\n");
        sb.append("expires: Thu, 01 Jan 1970 00:00:00 GMT\n");
        sb.append("pragma: no-cache\n");
        sb.append("strict-transport-security: max-age=31536000\n");
        sb.append("x-content-type-options: nosniff\n");
        sb.append("access-control-allow-origin: *\n\n");
        sb.append("[\n");
        for (int i = 1; i <= 300; i++) {
            sb.append("  {\"id\": ").append(i).append(", \"name\": \"item-").append(i).append("\"},\n");
        }
        sb.append("]\n");

        int inputLines = (int) sb.toString().lines().count();
        var result = optimizer.optimize(input(sb.toString(), InputType.CURL));
        int outputLines = result.summary().size() + result.details().size();

        // ~336 lines → ~55 lines: at least 5x compression
        assertThat(outputLines).isLessThan(inputLines / 5);

        // Key signals preserved
        String combined = combined(result);
        assertThat(combined).contains("HTTP/2 200");
        assertThat(combined).contains("content-type: application/json");
        assertThat(combined).contains("x-request-id: req-abc-789");
        assertThat(combined).contains("more lines");

        // Noise removed
        assertThat(combined).doesNotContain("curl verbose");
        assertThat(combined).doesNotContain("server: nginx");
        assertThat(combined).doesNotContain("cache-control");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.CURL))).isNotNull();
        assertThat(optimizer.optimize(input("", InputType.CURL)).status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("curl -s https://example.com", List.of("curl", "-s", "https://example.com"),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
