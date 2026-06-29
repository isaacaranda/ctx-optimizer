package com.company.ctx.cli;

import com.company.ctx.install.ClaudeGlobalInstaller;
import com.company.ctx.install.PlatformPaths;
import com.company.ctx.metrics.DailyGain;
import com.company.ctx.metrics.GainReportRenderer;
import com.company.ctx.metrics.GainSummary;
import com.company.ctx.metrics.MetricsRepository;
import com.company.ctx.metrics.OptimizationMetric;
import com.company.ctx.statusline.StatusLineService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CliCommandTest {

    @TempDir
    Path tempDirectory;

    @Test
    void versionPrintsApplicationVersion() {
        var execution = execute("version");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("ctx-optimizer 0.1.0");
    }

    @Test
    void optimizeReadsStdinAndPrintsSummary() {
        var execution = executeWithInput("hello\nworld\n", "optimize");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("[GenericOptimizer]");
        assertThat(execution.out()).contains("Original lines: 2");
    }

    @Test
    void runBlocksDangerousCommands() {
        var execution = execute("run", "rm", "-rf", "target");

        assertThat(execution.exitCode()).isEqualTo(2);
        assertThat(execution.err()).contains("Command blocked");
    }

    @Test
    void optimizeCanRenderJson() {
        var execution = executeWithInput("hello\n", "optimize", "--json");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("\"optimizer\" : \"GenericOptimizer\"");
    }

    @Test
    void claudePreHookDeniesDangerousBashCommand() {
        String event = """
                {"hook_event_name":"PreToolUse","tool_name":"Bash","tool_input":{"command":"rm -rf target"}}
                """;

        var execution = executeWithInput(event, "claude-hook", "pre");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("\"permissionDecision\":\"deny\"");
    }

    @Test
    void claudePostHookReturnsUpdatedBashOutput() {
        String event = """
                {"hook_event_name":"PostToolUse","tool_name":"Bash","cwd":".",
                 "tool_input":{"command":"git status"},
                 "tool_response":{"stdout":"On branch main\\nnothing to commit, working tree clean\\n","stderr":"","interrupted":false,"isImage":false}}
                """;

        var execution = executeWithInput(event, "claude-hook", "post");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("\"updatedToolOutput\"");
        assertThat(execution.out()).contains("GitStatusOptimizer");
    }

    // -------------------------------------------------------------------------
    // Gain command tests
    // -------------------------------------------------------------------------

    @Test
    void gainDefaultSummaryExitsZero() {
        var execution = executeWithStubGainRenderer("gain");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("Commands optimized");
        assertThat(execution.out()).contains("5");
    }

    @Test
    void gainDailyExitsZero() {
        var execution = executeWithStubGainRenderer("gain", "--daily");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("CTX Optimizer");
        assertThat(execution.out()).contains("2024-06-15");
    }

    @Test
    void gainHistoryExitsZero() {
        var execution = executeWithStubGainRenderer("gain", "--history");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("CTX Optimizer");
        assertThat(execution.out()).contains("GitStatusOptimizer");
    }

    @Test
    void gainSessionWithIdExitsZero() {
        var execution = executeWithStubGainRenderer("gain", "--session", "--session-id", "my-session-id");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("Commands optimized");
        assertThat(execution.out()).contains("5");
    }

    @Test
    void gainJsonExitsZeroAndOutputContainsJsonField() {
        var execution = executeWithStubGainRenderer("gain", "--json");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("commandCount");
        assertThat(execution.out()).doesNotContain("unavailable");
    }

    @Test
    void gainSessionWithoutSessionIdExitsWithCode2() {
        var execution = execute("gain", "--session");

        assertThat(execution.exitCode()).isEqualTo(2);
        assertThat(execution.err()).containsIgnoringCase("session-id");
    }

    @Test
    void installWithConflictingStatuslineFlagsExitsWithCode2() {
        var execution = execute("install", "claude", "--global", "--statusline", "--no-statusline");

        assertThat(execution.exitCode()).isEqualTo(2);
    }

    @Test
    void installsDiagnosesAndUninstallsGlobalClaudeIntegration() throws Exception {
        Path sourceJar = tempDirectory.resolve("ctx-optimizer-download.jar");
        Files.writeString(sourceJar, "jar-content");
        Path home = tempDirectory.resolve("home");
        Path installDirectory = tempDirectory.resolve("data/ctx-optimizer");
        PlatformPaths paths = new PlatformPaths(
                installDirectory,
                installDirectory.resolve("ctx-optimizer.jar"),
                home.resolve(".claude/settings.json"));
        ClaudeGlobalInstaller installer = new ClaudeGlobalInstaller(new ObjectMapper(), paths, sourceJar, 21);
        CtxCommand command = CtxCommand.createDefault(new ByteArrayInputStream(new byte[0]), installer);

        var install = execute(command, "install", "claude", "--global");
        var doctor = execute(command, "doctor");
        var uninstall = execute(command, "uninstall", "claude", "--global");

        assertThat(install.exitCode()).isZero();
        assertThat(install.out()).contains("installed globally");
        assertThat(doctor.exitCode()).isZero();
        assertThat(doctor.out()).contains("OK Claude PreToolUse hook");
        assertThat(uninstall.exitCode()).isZero();
        assertThat(paths.installedJar()).doesNotExist();
    }

    // -------------------------------------------------------------------------
    // Statusline command tests
    // -------------------------------------------------------------------------

    @Test
    void statuslineWithNoDataOutputsNoCommandsMessage() {
        StubMetricsRepository repo = new StubMetricsRepository();
        repo.stubSummary = new GainSummary(0, 0, 0, 0);
        Clock fixedClock = Clock.fixed(Instant.parse("2024-06-15T12:00:00Z"), ZoneOffset.UTC);
        StatusLineService statusLineService = new StatusLineService(repo, fixedClock, (node, json) -> "");
        CtxCommand command = CtxCommand.createForStatuslineTesting(
                new ByteArrayInputStream("{\"session_id\":\"test\"}".getBytes(StandardCharsets.UTF_8)),
                statusLineService);

        var execution = execute(command, "statusline");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("CTX | no optimized commands");
    }

    @Test
    void statuslineWithDataOutputsTwoLineCTXSummary() {
        StubMetricsRepository repo = new StubMetricsRepository();
        repo.stubSummary = new GainSummary(14, 142_000, 184_000, 42_000);
        Clock fixedClock = Clock.fixed(Instant.parse("2024-06-15T12:00:00Z"), ZoneOffset.UTC);
        StatusLineService statusLineService = new StatusLineService(
                repo, fixedClock, (node, json) -> "[Opus] project | context 32%");
        CtxCommand command = CtxCommand.createForStatuslineTesting(
                new ByteArrayInputStream("{\"session_id\":\"test\"}".getBytes(StandardCharsets.UTF_8)),
                statusLineService);

        var execution = execute(command, "statusline");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("CTX | 14 cmds");
        assertThat(execution.out()).contains("184.0 KB -> 42.0 KB");
        assertThat(execution.out()).contains("saved 77%");
    }

    @Test
    void statuslineReadsJsonFromStdin() {
        StubMetricsRepository repo = new StubMetricsRepository();
        repo.stubSummary = new GainSummary(3, 30_000, 60_000, 30_000);
        Clock fixedClock = Clock.fixed(Instant.parse("2024-06-15T12:00:00Z"), ZoneOffset.UTC);
        StatusLineService statusLineService = new StatusLineService(repo, fixedClock, (node, json) -> "");
        CtxCommand command = CtxCommand.createForStatuslineTesting(
                new ByteArrayInputStream("{\"session_id\":\"session-42\"}".getBytes(StandardCharsets.UTF_8)),
                statusLineService);

        var execution = execute(command, "statusline");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("3 cmds");
    }

    private Execution execute(String... args) {
        return executeWithInput("", args);
    }

    private Execution executeWithInput(String input, String... args) {
        CtxCommand command = CtxCommand.createDefault(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));
        return execute(command, args);
    }

    private Execution executeWithStubGainRenderer(String... args) {
        StubMetricsRepository repo = new StubMetricsRepository();
        repo.stubSummary = new GainSummary(5, 100_000, 200_000, 100_000);
        repo.stubDaily = List.of(new DailyGain(LocalDate.of(2024, 6, 15), 3, 50_000));
        repo.stubHistory = List.of(new OptimizationMetric(
                Instant.parse("2024-06-15T10:00:00Z"), "s1", "GitStatusOptimizer", 1_000, 250, 100, 25));
        Clock fixedClock = Clock.fixed(Instant.parse("2024-06-15T12:00:00Z"), ZoneOffset.UTC);
        GainReportRenderer renderer = new GainReportRenderer(repo, fixedClock);
        CtxCommand command = CtxCommand.createForTesting(
                new ByteArrayInputStream(new byte[0]), renderer);
        return execute(command, args);
    }

    private Execution execute(CtxCommand command, String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine commandLine = new CommandLine(command);
        commandLine.setOut(new PrintWriter(out));
        commandLine.setErr(new PrintWriter(err));
        int exitCode = commandLine.execute(args);
        return new Execution(exitCode, out.toString(), err.toString());
    }

    @Test
    void gitLogTypeIsRecognized() {
        String log = "commit abc1234567890abcdef1234567890abcdef123456\n" +
                     "Author: Test User <test@example.com>\n" +
                     "Date:   Mon Jun 29 10:00:00 2026 -0400\n\n" +
                     "    feat: test commit\n\n";
        String event = buildHookEvent("git log", log);

        var execution = executeWithInput(event, "claude-hook", "post");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("GitLogOptimizer");
        assertThat(execution.out()).contains("feat: test commit");
        // Full hash should be stripped
        assertThat(execution.out()).doesNotContain("abc1234567890abcdef1234567890abcdef123456");
    }

    @Test
    void dockerPsTypeIsRecognized() {
        String ps = "CONTAINER ID   IMAGE        COMMAND   CREATED     STATUS     PORTS   NAMES\n" +
                    "a1b2c3d4e5f6   nginx:1.25   \"ng…\"     1 hour ago  Up 1 hour  :80->80  web\n";
        String event = buildHookEvent("docker ps", ps);

        var execution = executeWithInput(event, "claude-hook", "post");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("DockerOptimizer");
        assertThat(execution.out()).contains("nginx:1.25");
        // CREATED column stripped
        assertThat(execution.out()).doesNotContain("1 hour ago");
    }

    @Test
    void catTypeIsRecognized() {
        String content = "hello world\n";
        String event = buildHookEvent("cat file.txt", content);

        var execution = executeWithInput(event, "claude-hook", "post");

        assertThat(execution.exitCode()).isZero();
        assertThat(execution.out()).contains("CatOptimizer");
        assertThat(execution.out()).contains("hello world");
        assertThat(execution.out()).contains("1 lines");
    }

    private String buildHookEvent(String command, String output) {
        // Escape output for JSON: backslash, quote, newline, carriage return
        String escaped = output.replace("\\", "\\\\")
                               .replace("\"", "\\\"")
                               .replace("\n", "\\n")
                               .replace("\r", "\\r");
        return "{\"hook_event_name\":\"PostToolUse\",\"tool_name\":\"Bash\",\"cwd\":\".\",\n" +
               "\"tool_input\":{\"command\":\"" + command + "\"},\n" +
               "\"tool_response\":{\"stdout\":\"" + escaped + "\",\"stderr\":\"\",\"interrupted\":false,\"isImage\":false}}";
    }

    private record Execution(int exitCode, String out, String err) {
    }

    private static class StubMetricsRepository implements MetricsRepository {
        GainSummary stubSummary = new GainSummary(0, 0, 0, 0);
        List<DailyGain> stubDaily = List.of();
        List<OptimizationMetric> stubHistory = List.of();

        @Override
        public void record(OptimizationMetric metric) {}

        @Override
        public GainSummary summary(Instant since, String sessionId) {
            return stubSummary;
        }

        @Override
        public List<DailyGain> daily(Instant since) {
            return stubDaily;
        }

        @Override
        public List<OptimizationMetric> recent(Instant since, int limit) {
            return stubHistory;
        }

        @Override
        public void purgeOlderThan(Instant cutoff) {}
    }
}
