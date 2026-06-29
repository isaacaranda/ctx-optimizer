package com.company.ctx.optimizers.logs;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LogOptimizerTest {

    // -------------------------------------------------------------------------
    // Simple log mode (original behaviour)
    // -------------------------------------------------------------------------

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

    // -------------------------------------------------------------------------
    // JSON log mode — detection
    // -------------------------------------------------------------------------

    @Test
    void detectsJsonLogFormatAndCompressesToOneLine() {
        String logs = jsonEntry("00:26:00.215", "INFO",
                "com.example.services.GetMetadataOperation",
                "[execute] Getting metadata",
                "req-abc-123");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        assertThat(result.details()).hasSize(1);
        String line = result.details().get(0);
        assertThat(line).contains("00:26:00.215");
        assertThat(line).contains("INFO");
        assertThat(line).contains("GetMetadataOperation");
        assertThat(line).contains("[execute] Getting metadata");
        assertThat(line).contains("[req=req-abc-");
    }

    @Test
    void jsonModeCountsLevelsSummary() {
        String logs = jsonEntry("10:00:00.000", "INFO",  "com.example.ServiceA", "msg1", "r1")
                + jsonEntry("10:00:01.000", "WARN",  "com.example.ServiceB", "msg2", "r2")
                + jsonEntry("10:00:02.000", "ERROR", "com.example.ServiceC", "msg3", "r3");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        assertThat(result.summary()).contains("INFO: 1", "WARN: 1", "ERROR: 1");
    }

    @Test
    void jsonModeDropsDebugAndTrace() {
        String logs = jsonEntry("10:00:00.000", "DEBUG", "com.example.Svc", "debug msg", "r1")
                + jsonEntry("10:00:01.000", "TRACE", "com.example.Svc", "trace msg", "r2")
                + jsonEntry("10:00:02.000", "INFO",  "com.example.Svc", "info msg",  "r3");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        String allDetails = String.join("\n", result.details());
        assertThat(allDetails).doesNotContain("debug msg");
        assertThat(allDetails).doesNotContain("trace msg");
        assertThat(allDetails).contains("info msg");
        assertThat(result.summary()).anyMatch(s -> s.startsWith("DEBUG/TRACE:"));
    }

    @Test
    void jsonModeDeduplicatesInfoByMessage() {
        String logs = jsonEntry("10:00:00.000", "INFO", "com.example.Svc", "repeated message", "r1")
                + jsonEntry("10:00:01.000", "INFO", "com.example.Svc", "repeated message", "r2")
                + jsonEntry("10:00:02.000", "INFO", "com.example.Svc", "repeated message", "r3");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        assertThat(result.summary()).contains("INFO: 3");
        long linesWithMessage = result.details().stream()
                .filter(d -> d.contains("repeated message")).count();
        assertThat(linesWithMessage).isEqualTo(1);
        assertThat(result.details().get(0)).contains("x3");
    }

    @Test
    void jsonModeErrorsShownBeforeInfo() {
        String logs = jsonEntry("10:00:00.000", "INFO",  "com.example.Svc", "some info", "r1")
                + jsonEntry("10:00:01.000", "ERROR", "com.example.Svc", "boom",      "r2");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        assertThat(result.details()).hasSizeGreaterThanOrEqualTo(2);
        int errorIdx = indexOfContaining(result.details(), "boom");
        int infoIdx  = indexOfContaining(result.details(), "some info");
        assertThat(errorIdx).isLessThan(infoIdx);
    }

    @Test
    void jsonModeShortensDottedLoggerName() {
        String logs = jsonEntry("10:00:00.000", "INFO",
                "com.mercadolibre.ads_search.services.MyService",
                "hello", "r1");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        String line = result.details().get(0);
        assertThat(line).contains("MyService");
        assertThat(line).doesNotContain("com.mercadolibre");
    }

    @Test
    void jsonModeTruncatesLongMessage() {
        String longMsg = "A".repeat(150);
        String logs = jsonEntry("10:00:00.000", "INFO", "com.example.Svc", longMsg, "r1");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        String line = result.details().get(0);
        assertThat(line).contains("A".repeat(100) + "…");
        assertThat(line).doesNotContain("A".repeat(101) + "A");
    }

    @Test
    void jsonModeShortensRequestId() {
        String logs = jsonEntry("10:00:00.000", "INFO", "com.example.Svc", "msg",
                "39deb220-02ef-470e-aca0-79f33476f3e4");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        String line = result.details().get(0);
        assertThat(line).contains("[req=39deb220]");
    }

    @Test
    void significantCompressionPreservingKeySignals() {
        // 3 entries × ~13 lines each = ~39 lines of input
        String logs = jsonEntry("10:00:00.000", "ERROR", "com.example.ServiceA", "connection refused",   "err-req-123")
                + jsonEntry("10:00:01.000", "WARN",  "com.example.ServiceB", "high latency detected", "warn-req-456")
                + jsonEntry("10:00:02.000", "INFO",  "com.example.ServiceC", "request processed",     "info-req-789");

        int inputLines = (int) logs.lines().count();
        OptimizationResult result = new LogOptimizer().optimize(input(logs));
        String output = String.join("\n", result.details());

        // Significant compression: ~39 lines → 3 lines
        assertThat(result.optimizedLines()).isLessThan(inputLines / 5);

        // Key signals preserved in output
        assertThat(output).contains("connection refused");
        assertThat(output).contains("high latency detected");
        assertThat(output).contains("request processed");
        assertThat(output).contains("ServiceA");
        assertThat(output).contains("ServiceB");
        assertThat(output).contains("ServiceC");
        assertThat(output).contains("[req=err-req-");
    }

    @Test
    void highVolumeUniqueInfoEntriesCompressEachToOneLine() {
        // 20 different INFO entries × ~13 lines = ~260 lines of input
        StringBuilder logs = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            logs.append(jsonEntry(String.format("10:00:%02d.000", i),
                    "INFO", "com.example.Service" + i, "processing item " + i, "req-" + i));
        }
        int inputLines = (int) logs.toString().lines().count();
        OptimizationResult result = new LogOptimizer().optimize(input(logs.toString()));
        String output = String.join("\n", result.details());

        // Each entry compressed from ~13 lines to 1 line: at least 10x reduction
        assertThat(result.optimizedLines()).isLessThan(inputLines / 10);

        // Every message still present
        for (int i = 0; i < 20; i++) {
            assertThat(output).contains("processing item " + i);
        }
    }

    @Test
    void repeatedMessagesCollapseToOneLineWithCount() {
        // 15 identical INFO entries × ~13 lines = ~195 lines of input
        StringBuilder logs = new StringBuilder();
        for (int i = 0; i < 15; i++) {
            logs.append(jsonEntry(String.format("10:00:%02d.000", i),
                    "INFO", "com.example.Poller", "polling upstream service", "req-" + i));
        }
        int inputLines = (int) logs.toString().lines().count();
        OptimizationResult result = new LogOptimizer().optimize(input(logs.toString()));
        String output = String.join("\n", result.details());

        // 195 lines → 1 detail line: at least 30x reduction
        assertThat(result.optimizedLines()).isLessThan(inputLines / 30);

        // Message preserved once, count shown
        assertThat(output).contains("polling upstream service");
        assertThat(output).contains("x15");
    }

    @Test
    void debugAndTraceDroppedLeaveOnlyUsefulSignal() {
        // 8 DEBUG + 8 TRACE + 2 INFO = 18 entries × ~13 lines = ~234 input lines
        StringBuilder logs = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            logs.append(jsonEntry("10:00:0" + i + ".000", "DEBUG", "com.example.Svc", "debug noise " + i, "d" + i));
            logs.append(jsonEntry("10:00:1" + i + ".000", "TRACE", "com.example.Svc", "trace noise " + i, "t" + i));
        }
        logs.append(jsonEntry("10:01:00.000", "INFO", "com.example.Svc", "order created", "order-req-1"));
        logs.append(jsonEntry("10:01:01.000", "INFO", "com.example.Svc", "payment confirmed", "pay-req-2"));

        int inputLines = (int) logs.toString().lines().count();
        OptimizationResult result = new LogOptimizer().optimize(input(logs.toString()));
        String output = String.join("\n", result.details());

        // 234 lines → 2 useful lines: at least 20x reduction
        assertThat(result.optimizedLines()).isLessThan(inputLines / 20);

        // Useful INFO signals preserved
        assertThat(output).contains("order created");
        assertThat(output).contains("payment confirmed");

        // DEBUG/TRACE noise absent
        assertThat(output).doesNotContain("debug noise");
        assertThat(output).doesNotContain("trace noise");
    }

    @Test
    void singleErrorNeverLostInSeaOfInfo() {
        // 19 INFO + 1 ERROR = 20 entries × ~13 lines = ~260 input lines
        StringBuilder logs = new StringBuilder();
        for (int i = 0; i < 19; i++) {
            logs.append(jsonEntry(String.format("10:00:%02d.000", i),
                    "INFO", "com.example.Svc", "routine operation " + i, "req-" + i));
        }
        logs.append(jsonEntry("10:00:19.000", "ERROR",
                "com.example.PaymentService", "charge declined: insufficient funds", "err-req-pay-99"));

        OptimizationResult result = new LogOptimizer().optimize(input(logs.toString()));
        String output = String.join("\n", result.details());

        // ERROR message always present regardless of volume
        assertThat(output).contains("charge declined: insufficient funds");
        assertThat(output).contains("PaymentService");
        assertThat(output).contains("[req=err-req-]");

        // ERROR appears before INFO lines
        int errorIdx = indexOfContaining(result.details(), "charge declined");
        int infoIdx  = indexOfContaining(result.details(), "routine operation");
        assertThat(errorIdx).isLessThan(infoIdx);
    }

    @Test
    void jsonModeReturnsSuccess() {
        String logs = jsonEntry("10:00:00.000", "INFO", "com.example.Svc", "msg", "r1");

        OptimizationResult result = new LogOptimizer().optimize(input(logs));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    @Test
    void emptyInputReturnsSuccess() {
        OptimizationResult result = new LogOptimizer().optimize(input(""));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(result.summary()).contains("INFO: 0", "WARN: 0", "ERROR: 0");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private OptimizationInput input(String content) {
        return new OptimizationInput("docker logs app", List.of(), content, "", Path.of("."), InputType.LOGS, Map.of());
    }

    /** Builds one pretty-printed JSON log entry matching the real-world format. */
    private String jsonEntry(String time, String level, String loggerName, String message, String requestId) {
        return "2026-06-29 " + time + " " + level + " {\n"
                + "  \"@timestamp\": \"2026-06-29T" + time + "-04:00\",\n"
                + "  \"message\": \"" + message + "\",\n"
                + "  \"logger_name\": \"" + loggerName + "\",\n"
                + "  \"thread_name\": \"reactor-http-epoll-2\",\n"
                + "  \"level\": \"" + level + "\",\n"
                + "  \"level_value\": 20000,\n"
                + "  \"trace_id\": \"000000000000000079cee57dcff078c0\",\n"
                + "  \"trace_flags\": \"00\",\n"
                + "  \"request_id\": \"" + requestId + "\",\n"
                + "  \"span_id\": \"13083ffb62d588a1\"\n"
                + "}\n";
    }

    private int indexOfContaining(List<String> list, String substring) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).contains(substring)) return i;
        }
        return -1;
    }
}
