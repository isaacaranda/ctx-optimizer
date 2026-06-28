package com.company.ctx.install;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.ProcessBuilder.Redirect;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ClaudeGlobalInstallerTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @TempDir
    Path tempDirectory;

    private Path sourceJar;
    private PlatformPaths paths;
    private ClaudeGlobalInstaller installer;

    @BeforeEach
    void setUp() throws Exception {
        sourceJar = tempDirectory.resolve("downloaded.jar");
        Files.writeString(sourceJar, "universal-jar");
        Path home = tempDirectory.resolve("home");
        Path installDirectory = tempDirectory.resolve("data").resolve("ctx-optimizer");
        paths = new PlatformPaths(
                installDirectory,
                installDirectory.resolve("ctx-optimizer.jar"),
                home.resolve(".claude").resolve("settings.json"));
        installer = new ClaudeGlobalInstaller(mapper, paths, sourceJar, 21);
    }

    @Test
    void installCopiesJarBacksUpAndPreservesExistingSettings() throws Exception {
        Files.createDirectories(paths.claudeSettings().getParent());
        String existing = """
                {
                  "permissions": {"defaultMode": "default"},
                  "hooks": {
                    "PostToolUse": [{
                      "matcher": "Write",
                      "hooks": [{"type":"command","command":"existing-tool"}]
                    }]
                  }
                }
                """;
        Files.writeString(paths.claudeSettings(), existing);

        installer.install();

        assertThat(Files.readString(paths.installedJar())).isEqualTo("universal-jar");
        assertThat(Files.readString(paths.claudeSettings().resolveSibling("settings.json.bak")))
                .isEqualTo(existing);
        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        assertThat(settings.at("/permissions/defaultMode").asText()).isEqualTo("default");
        assertThat(settings.toString()).contains("existing-tool");
        assertThat(countManagedHandlers(settings, "PreToolUse")).isOne();
        assertThat(countManagedHandlers(settings, "PostToolUse")).isOne();
    }

    @Test
    void installIsIdempotent() throws Exception {
        installer.install();
        installer.install();

        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        assertThat(countManagedHandlers(settings, "PreToolUse")).isOne();
        assertThat(countManagedHandlers(settings, "PostToolUse")).isOne();
    }

    @Test
    void uninstallRemovesOnlyManagedHooksAndInstalledJar() throws Exception {
        installer.install();
        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode) settings).put("customSetting", true);
        mapper.writeValue(paths.claudeSettings().toFile(), settings);

        installer.uninstall();

        JsonNode remaining = mapper.readTree(paths.claudeSettings().toFile());
        assertThat(remaining.path("customSetting").asBoolean()).isTrue();
        assertThat(countManagedHandlers(remaining, "PreToolUse")).isZero();
        assertThat(countManagedHandlers(remaining, "PostToolUse")).isZero();
        assertThat(paths.installedJar()).doesNotExist();
    }

    @Test
    void doctorReportsHealthyInstallation() throws Exception {
        installer.install();

        DoctorReport report = installer.doctor();

        assertThat(report.healthy()).isTrue();
        assertThat(report.checks()).allMatch(check -> check.startsWith("OK"));
    }

    @Test
    void doctorReportsMissingInstallation() {
        DoctorReport report = installer.doctor();

        assertThat(report.healthy()).isFalse();
        assertThat(report.checks()).anyMatch(check -> check.startsWith("ERROR"));
    }

    @Test
    void windowsUninstallDefersDeletionWhenRunningFromInstalledJar() throws Exception {
        installer.install();
        AtomicReference<Path> scheduled = new AtomicReference<>();
        ClaudeGlobalInstaller runningInstalled = new ClaudeGlobalInstaller(
                mapper, paths, paths.installedJar(), 21, "Windows 11", scheduled::set);

        runningInstalled.uninstall();

        assertThat(scheduled.get()).isEqualTo(paths.installedJar());
    }

    @Test
    void windowsDeletionProcessUsesValidRedirects() {
        ProcessBuilder process = ClaudeGlobalInstaller.windowsDeletionProcess(paths.installedJar(), 123L);

        assertThat(process.redirectInput()).isEqualTo(Redirect.PIPE);
        assertThat(process.redirectOutput()).isEqualTo(Redirect.DISCARD);
        assertThat(process.redirectError()).isEqualTo(Redirect.DISCARD);
    }

    private long countManagedHandlers(JsonNode settings, String event) {
        long count = 0;
        for (JsonNode group : settings.path("hooks").path(event)) {
            for (JsonNode handler : group.path("hooks")) {
                if (handler.path("args").toString().contains("claude-hook")) {
                    count++;
                }
            }
        }
        return count;
    }
}
