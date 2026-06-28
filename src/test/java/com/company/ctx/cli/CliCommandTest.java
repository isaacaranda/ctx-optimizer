package com.company.ctx.cli;

import com.company.ctx.install.ClaudeGlobalInstaller;
import com.company.ctx.install.PlatformPaths;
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
        var execution = execute("gain");

        assertThat(execution.exitCode()).isZero();
    }

    @Test
    void gainDailyExitsZero() {
        var execution = execute("gain", "--daily");

        assertThat(execution.exitCode()).isZero();
    }

    @Test
    void gainHistoryExitsZero() {
        var execution = execute("gain", "--history");

        assertThat(execution.exitCode()).isZero();
    }

    @Test
    void gainSessionWithIdExitsZero() {
        var execution = execute("gain", "--session", "--session-id", "my-session-id");

        assertThat(execution.exitCode()).isZero();
    }

    @Test
    void gainJsonExitsZeroAndOutputContainsJsonField() {
        var execution = execute("gain", "--json");

        assertThat(execution.exitCode()).isZero();
        // When the renderer is available, expect JSON; otherwise "unavailable" message
        assertThat(execution.out()).satisfiesAnyOf(
                out -> assertThat(out).contains("commandCount"),
                out -> assertThat(out).containsIgnoringCase("unavailable")
        );
    }

    @Test
    void gainSessionWithoutSessionIdExitsWithCode2() {
        var execution = execute("gain", "--session");

        assertThat(execution.exitCode()).isEqualTo(2);
        assertThat(execution.err()).containsIgnoringCase("session-id");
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

    private Execution execute(String... args) {
        return executeWithInput("", args);
    }

    private Execution executeWithInput(String input, String... args) {
        CtxCommand command = CtxCommand.createDefault(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));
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

    private record Execution(int exitCode, String out, String err) {
    }
}
