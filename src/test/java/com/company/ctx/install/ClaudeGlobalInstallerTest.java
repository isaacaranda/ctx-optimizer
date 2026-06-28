package com.company.ctx.install;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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

    // -------------------------------------------------------------------------
    // Status line tests (Task 5)
    // -------------------------------------------------------------------------

    @Test
    void installWithInstallModeComposesStatusLineAndSavesBackup() throws Exception {
        installer.install(StatusLineMode.INSTALL, false, null);

        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        String statusCommand = settings.at("/env/statusCommand").asText();
        assertThat(statusCommand).contains("statusline");
        assertThat(statusCommand).startsWith("java -jar ");
        assertThat(statusCommand).contains(paths.installedJar().toAbsolutePath().normalize().toString());

        Path backup = paths.installDirectory().resolve("statusline-backup.json");
        assertThat(backup).exists();
    }

    @Test
    void installWithSkipModeDoesNotTouchStatusLine() throws Exception {
        Files.createDirectories(paths.claudeSettings().getParent());
        Files.writeString(paths.claudeSettings(),
                "{\"env\": {\"statusCommand\": \"original-command\"}}");

        installer.install(StatusLineMode.SKIP, false, null);

        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        assertThat(settings.at("/env/statusCommand").asText()).isEqualTo("original-command");
        assertThat(paths.installDirectory().resolve("statusline-backup.json")).doesNotExist();
    }

    @Test
    void installWithPromptModeAndUserDeclineDoesNotSetStatusLine() throws Exception {
        installer.install(StatusLineMode.PROMPT, true, false);

        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        assertThat(settings.at("/env/statusCommand").isMissingNode()).isTrue();
        assertThat(paths.installDirectory().resolve("statusline-backup.json")).doesNotExist();
    }

    @Test
    void installWithPromptModeAndUserApprovalSetsStatusLine() throws Exception {
        installer.install(StatusLineMode.PROMPT, true, true);

        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        String statusCommand = settings.at("/env/statusCommand").asText();
        assertThat(statusCommand).contains("statusline");
        assertThat(statusCommand).startsWith("java -jar ");
        assertThat(paths.installDirectory().resolve("statusline-backup.json")).exists();
    }

    @Test
    void installNonInteractivePromptModeSkipsStatusLine() throws Exception {
        installer.install(StatusLineMode.PROMPT, false, null);

        // Settings file may not exist, or if it does, no statusCommand should be set
        if (Files.exists(paths.claudeSettings())) {
            JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
            assertThat(settings.at("/env/statusCommand").isMissingNode()).isTrue();
        }
        assertThat(paths.installDirectory().resolve("statusline-backup.json")).doesNotExist();
    }

    @Test
    void idempotentReinstallDoesNotOverwriteExistingBackup() throws Exception {
        // First install: sets status line, saves backup with null original
        installer.install(StatusLineMode.INSTALL, false, null);
        Path backup = paths.installDirectory().resolve("statusline-backup.json");
        String firstBackupContent = Files.readString(backup);

        // Second install: backup already exists, must not be overwritten
        installer.install(StatusLineMode.INSTALL, false, null);

        assertThat(Files.readString(backup)).isEqualTo(firstBackupContent);
    }

    @Test
    void uninstallRestoresStatusLineWhenCommandMatchesManagedCommand() throws Exception {
        Files.createDirectories(paths.claudeSettings().getParent());
        Files.writeString(paths.claudeSettings(),
                "{\"env\": {\"statusCommand\": \"original-command\"}}");

        installer.install(StatusLineMode.INSTALL, false, null);
        // Now statusCommand == managed command, backup has original-command

        installer.uninstall();

        // statusCommand should be restored to "original-command"
        assertThat(Files.exists(paths.claudeSettings())).isTrue();
        JsonNode remaining = mapper.readTree(paths.claudeSettings().toFile());
        assertThat(remaining.at("/env/statusCommand").asText()).isEqualTo("original-command");
        // Backup should be deleted
        assertThat(paths.installDirectory().resolve("statusline-backup.json")).doesNotExist();
    }

    @Test
    void uninstallDoesNotRestoreWhenUserModifiedStatusLine() throws Exception {
        installer.install(StatusLineMode.INSTALL, false, null);
        // Simulate user manually changing the status command
        JsonNode settings = mapper.readTree(paths.claudeSettings().toFile());
        ((ObjectNode) settings.path("env")).put("statusCommand", "user-custom-command");
        mapper.writeValue(paths.claudeSettings().toFile(), settings);

        installer.uninstall();

        // User's custom command should remain
        if (Files.exists(paths.claudeSettings())) {
            JsonNode remaining = mapper.readTree(paths.claudeSettings().toFile());
            assertThat(remaining.at("/env/statusCommand").asText()).isEqualTo("user-custom-command");
        }
    }

    @Test
    void uninstallKeepsMetricsDatabase() throws Exception {
        installer.install();
        // Create a fake metrics.db
        Files.createDirectories(paths.metricsDatabase().getParent());
        Files.writeString(paths.metricsDatabase(), "fake-metrics-data");

        installer.uninstall();

        assertThat(paths.metricsDatabase()).exists();
        assertThat(Files.readString(paths.metricsDatabase())).isEqualTo("fake-metrics-data");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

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
