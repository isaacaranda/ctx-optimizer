package com.company.ctx.install;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ClaudeGlobalInstaller {
    private static final String PRE_EVENT = "PreToolUse";
    private static final String POST_EVENT = "PostToolUse";

    /** Key inside the Claude settings {@code env} object that holds the status-line command. */
    private static final String ENV_KEY = "env";
    private static final String STATUS_COMMAND_KEY = "statusCommand";

    /** File name (relative to installDirectory) where the original status-line value is backed up. */
    private static final String STATUSLINE_BACKUP_FILE = "statusline-backup.json";

    private final ObjectMapper mapper;
    private final PlatformPaths paths;
    private final Path sourceJar;
    private final int javaVersion;
    private final String osName;
    private final DeferredDeletion deferredDeletion;

    public ClaudeGlobalInstaller(ObjectMapper mapper, PlatformPaths paths, Path sourceJar, int javaVersion) {
        this(mapper, paths, sourceJar, javaVersion, System.getProperty("os.name"),
                ClaudeGlobalInstaller::scheduleWindowsDeletion);
    }

    ClaudeGlobalInstaller(ObjectMapper mapper, PlatformPaths paths, Path sourceJar, int javaVersion,
                          String osName, DeferredDeletion deferredDeletion) {
        this.mapper = mapper;
        this.paths = paths;
        this.sourceJar = sourceJar;
        this.javaVersion = javaVersion;
        this.osName = osName == null ? "" : osName;
        this.deferredDeletion = deferredDeletion;
    }

    /**
     * Installs ctx-optimizer hooks into Claude Code's global settings.
     * Equivalent to {@code install(StatusLineMode.SKIP, false, null)} — the status-line setting
     * is left untouched. Existing callers continue to work without change.
     */
    public void install() throws IOException {
        install(StatusLineMode.SKIP, false, null);
    }

    /**
     * Installs ctx-optimizer hooks and optionally composes the managed status-line command.
     *
     * @param mode          controls whether to write the status-line command ({@link StatusLineMode})
     * @param interactive   {@code true} when a human is present and can be prompted
     * @param promptAnswer  pre-supplied answer for tests ({@code true} = approve, {@code false} = decline,
     *                      {@code null} = no answer available); only used when {@code mode == PROMPT && interactive}
     */
    public void install(StatusLineMode mode, boolean interactive, Boolean promptAnswer) throws IOException {
        if (!Files.isRegularFile(sourceJar)) {
            throw new IOException("Installer source is not a JAR file: " + sourceJar);
        }
        Files.createDirectories(paths.installDirectory());
        Files.copy(sourceJar, paths.installedJar(), StandardCopyOption.REPLACE_EXISTING);

        ObjectNode settings = readSettings();
        removeManagedHooks(settings);
        addManagedHook(settings, PRE_EVENT, "pre", 10, "Validating command with ctx-optimizer");
        addManagedHook(settings, POST_EVENT, "post", 30, "Optimizing command output");

        if (shouldApplyStatusLine(mode, interactive, promptAnswer)) {
            applyStatusLine(settings);
        }

        writeSettings(settings);
    }

    public void uninstall() throws IOException {
        if (Files.exists(paths.claudeSettings())) {
            ObjectNode settings = readSettings();
            boolean hooksChanged = removeManagedHooks(settings);
            boolean statusLineChanged = restoreStatusLine(settings);
            if (hooksChanged || statusLineChanged) {
                writeSettings(settings);
            }
        } else {
            // Settings file is gone; clean up any leftover backup
            Files.deleteIfExists(statusLineBackupPath());
        }
        boolean deferred = isWindows() && samePath(sourceJar, paths.installedJar());
        if (deferred && Files.exists(paths.installedJar())) {
            deferredDeletion.schedule(paths.installedJar());
        } else {
            Files.deleteIfExists(paths.installedJar());
        }
        if (!deferred && Files.isDirectory(paths.installDirectory()) && isDirectoryEmpty(paths.installDirectory())) {
            Files.delete(paths.installDirectory());
        }
    }

    public DoctorReport doctor() {
        List<String> checks = new ArrayList<>();
        checks.add(javaVersion >= 21
                ? "OK Java " + javaVersion
                : "ERROR Java 21 or newer is required (found " + javaVersion + ")");
        checks.add(Files.isRegularFile(paths.installedJar())
                ? "OK Installed JAR: " + paths.installedJar()
                : "ERROR Installed JAR not found: " + paths.installedJar());

        try {
            ObjectNode settings = readSettings();
            checks.add(hasManagedHook(settings, PRE_EVENT, "pre")
                    ? "OK Claude PreToolUse hook"
                    : "ERROR Claude PreToolUse hook is missing");
            checks.add(hasManagedHook(settings, POST_EVENT, "post")
                    ? "OK Claude PostToolUse hook"
                    : "ERROR Claude PostToolUse hook is missing");
        } catch (IOException exception) {
            checks.add("ERROR Claude settings: " + exception.getMessage());
        }

        boolean healthy = checks.stream().allMatch(check -> check.startsWith("OK"));
        return new DoctorReport(healthy, checks);
    }

    // -------------------------------------------------------------------------
    // Status-line lifecycle
    // -------------------------------------------------------------------------

    private boolean shouldApplyStatusLine(StatusLineMode mode, boolean interactive, Boolean promptAnswer) {
        return switch (mode) {
            case INSTALL -> true;
            case SKIP -> false;
            case PROMPT -> interactive && Boolean.TRUE.equals(promptAnswer);
        };
    }

    /**
     * Writes the managed status-line command into {@code settings}, and saves the original value
     * to the backup file if the backup does not already exist.
     */
    private void applyStatusLine(ObjectNode settings) throws IOException {
        Path backup = statusLineBackupPath();
        if (!Files.exists(backup)) {
            saveStatusLineBackup(settings, backup);
        }
        ObjectNode env = envObject(settings);
        env.put(STATUS_COMMAND_KEY, managedStatusCommand());
    }

    /**
     * Restores the original status-line command if the backup exists and the current command
     * still matches the managed command (protecting user-modified configs).
     *
     * @return {@code true} if {@code settings} was modified
     */
    private boolean restoreStatusLine(ObjectNode settings) throws IOException {
        Path backup = statusLineBackupPath();
        if (!Files.exists(backup)) {
            return false;
        }

        String currentCommand = currentStatusCommandText(settings);
        boolean commandMatches = managedStatusCommand().equals(currentCommand);

        if (commandMatches) {
            // Restore the original value from backup
            JsonNode backupNode = mapper.readTree(backup.toFile());
            JsonNode originalValue = backupNode.get(STATUS_COMMAND_KEY);

            if (originalValue == null || originalValue.isNull()) {
                // No original command — remove the key
                JsonNode envNode = settings.get(ENV_KEY);
                if (envNode instanceof ObjectNode env) {
                    env.remove(STATUS_COMMAND_KEY);
                    if (env.isEmpty()) {
                        settings.remove(ENV_KEY);
                    }
                }
            } else {
                ObjectNode env = envObject(settings);
                env.set(STATUS_COMMAND_KEY, originalValue.deepCopy());
            }
        }

        // Clean up the backup regardless of whether we actually restored
        Files.delete(backup);
        return commandMatches;
    }

    private void saveStatusLineBackup(ObjectNode settings, Path backup) throws IOException {
        JsonNode currentEnvNode = settings.get(ENV_KEY);
        JsonNode currentValue = (currentEnvNode instanceof ObjectNode env)
                ? env.get(STATUS_COMMAND_KEY)
                : null;

        ObjectNode backupNode = mapper.createObjectNode();
        if (currentValue != null && !currentValue.isNull() && !currentValue.isMissingNode()) {
            backupNode.set(STATUS_COMMAND_KEY, currentValue.deepCopy());
        } else {
            backupNode.putNull(STATUS_COMMAND_KEY);
        }
        mapper.writerWithDefaultPrettyPrinter().writeValue(backup.toFile(), backupNode);
    }

    private String currentStatusCommandText(ObjectNode settings) {
        JsonNode envNode = settings.get(ENV_KEY);
        if (!(envNode instanceof ObjectNode env)) {
            return null;
        }
        JsonNode cmd = env.get(STATUS_COMMAND_KEY);
        if (cmd == null || cmd.isNull() || cmd.isMissingNode()) {
            return null;
        }
        return cmd.asText();
    }

    private ObjectNode envObject(ObjectNode settings) throws IOException {
        JsonNode envNode = settings.get(ENV_KEY);
        if (envNode == null) {
            return settings.putObject(ENV_KEY);
        }
        if (!(envNode instanceof ObjectNode env)) {
            throw new IOException("Claude settings 'env' must be a JSON object");
        }
        return env;
    }

    private String managedStatusCommand() {
        return "java -jar " + installedJarArgument() + " statusline";
    }

    private Path statusLineBackupPath() {
        return paths.installDirectory().resolve(STATUSLINE_BACKUP_FILE);
    }

    // -------------------------------------------------------------------------
    // Hook management
    // -------------------------------------------------------------------------

    private ObjectNode readSettings() throws IOException {
        if (!Files.exists(paths.claudeSettings())) {
            return mapper.createObjectNode();
        }
        JsonNode node = mapper.readTree(paths.claudeSettings().toFile());
        if (!(node instanceof ObjectNode objectNode)) {
            throw new IOException("Claude settings root must be a JSON object");
        }
        return objectNode;
    }

    private void addManagedHook(ObjectNode settings, String event, String mode, int timeout, String message)
            throws IOException {
        ObjectNode hooks = hooksObject(settings);
        ArrayNode eventHooks = eventArray(hooks, event);
        ObjectNode group = eventHooks.addObject();
        group.put("matcher", "Bash");
        ObjectNode handler = group.putArray("hooks").addObject();
        handler.put("type", "command");
        handler.put("command", "java");
        ArrayNode args = handler.putArray("args");
        args.add("-jar");
        args.add(installedJarArgument());
        args.add("claude-hook");
        args.add(mode);
        handler.put("timeout", timeout);
        handler.put("statusMessage", message);
    }

    private boolean removeManagedHooks(ObjectNode settings) throws IOException {
        JsonNode hooksNode = settings.get("hooks");
        if (hooksNode == null) {
            return false;
        }
        if (!(hooksNode instanceof ObjectNode hooks)) {
            throw new IOException("Claude settings 'hooks' must be a JSON object");
        }

        boolean changed = false;
        for (String event : List.of(PRE_EVENT, POST_EVENT)) {
            JsonNode eventNode = hooks.get(event);
            if (eventNode == null) {
                continue;
            }
            if (!(eventNode instanceof ArrayNode groups)) {
                throw new IOException("Claude hook event '" + event + "' must be a JSON array");
            }
            for (int groupIndex = groups.size() - 1; groupIndex >= 0; groupIndex--) {
                JsonNode groupNode = groups.get(groupIndex);
                if (!(groupNode instanceof ObjectNode group)) {
                    continue;
                }
                JsonNode handlersNode = group.get("hooks");
                if (!(handlersNode instanceof ArrayNode handlers)) {
                    continue;
                }
                for (int handlerIndex = handlers.size() - 1; handlerIndex >= 0; handlerIndex--) {
                    if (isManagedHandler(handlers.get(handlerIndex))) {
                        handlers.remove(handlerIndex);
                        changed = true;
                    }
                }
                if (handlers.isEmpty()) {
                    groups.remove(groupIndex);
                }
            }
            if (groups.isEmpty()) {
                hooks.remove(event);
            }
        }
        if (hooks.isEmpty()) {
            settings.remove("hooks");
        }
        return changed;
    }

    private boolean hasManagedHook(ObjectNode settings, String event, String mode) throws IOException {
        JsonNode hooksNode = settings.get("hooks");
        if (!(hooksNode instanceof ObjectNode hooks)) {
            return false;
        }
        JsonNode eventNode = hooks.get(event);
        if (!(eventNode instanceof ArrayNode groups)) {
            return false;
        }
        for (JsonNode group : groups) {
            for (JsonNode handler : group.path("hooks")) {
                if (isManagedHandler(handler) && containsArgument(handler.path("args"), mode)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isManagedHandler(JsonNode handler) {
        JsonNode args = handler.path("args");
        return "java".equals(handler.path("command").asText())
                && containsArgument(args, installedJarArgument())
                && containsArgument(args, "claude-hook");
    }

    private boolean containsArgument(JsonNode args, String expected) {
        if (!args.isArray()) {
            return false;
        }
        for (JsonNode argument : args) {
            if (expected.equals(argument.asText())) {
                return true;
            }
        }
        return false;
    }

    private ObjectNode hooksObject(ObjectNode settings) throws IOException {
        JsonNode hooksNode = settings.get("hooks");
        if (hooksNode == null) {
            return settings.putObject("hooks");
        }
        if (!(hooksNode instanceof ObjectNode hooks)) {
            throw new IOException("Claude settings 'hooks' must be a JSON object");
        }
        return hooks;
    }

    private ArrayNode eventArray(ObjectNode hooks, String event) throws IOException {
        JsonNode eventNode = hooks.get(event);
        if (eventNode == null) {
            return hooks.putArray(event);
        }
        if (!(eventNode instanceof ArrayNode array)) {
            throw new IOException("Claude hook event '" + event + "' must be a JSON array");
        }
        return array;
    }

    private void writeSettings(ObjectNode settings) throws IOException {
        Files.createDirectories(paths.claudeSettings().getParent());
        if (Files.exists(paths.claudeSettings())) {
            Files.copy(paths.claudeSettings(), backupPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Path temporary = paths.claudeSettings().resolveSibling("settings.json.tmp");
        mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), settings);
        try {
            Files.move(temporary, paths.claudeSettings(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, paths.claudeSettings(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Path backupPath() {
        return paths.claudeSettings().resolveSibling("settings.json.bak");
    }

    private String installedJarArgument() {
        return paths.installedJar().toAbsolutePath().normalize().toString();
    }

    private boolean isDirectoryEmpty(Path directory) throws IOException {
        try (var entries = Files.list(directory)) {
            return entries.findAny().isEmpty();
        }
    }

    private boolean isWindows() {
        return osName.toLowerCase(Locale.ROOT).contains("win");
    }

    private boolean samePath(Path first, Path second) {
        return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
    }

    private static void scheduleWindowsDeletion(Path path) throws IOException {
        windowsDeletionProcess(path, ProcessHandle.current().pid()).start();
    }

    static ProcessBuilder windowsDeletionProcess(Path path, long processId) {
        String escapedPath = path.toAbsolutePath().normalize().toString().replace("'", "''");
        String script = "$target='" + escapedPath + "'; "
                + "Wait-Process -Id " + processId + " -ErrorAction SilentlyContinue; "
                + "Remove-Item -LiteralPath $target -Force -ErrorAction SilentlyContinue; "
                + "$dir=Split-Path -Parent $target; "
                + "if ((Test-Path -LiteralPath $dir) -and "
                + "-not (Get-ChildItem -LiteralPath $dir -Force | Select-Object -First 1)) "
                + "{ Remove-Item -LiteralPath $dir -Force -ErrorAction SilentlyContinue }";
        return new ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-Command", script)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
    }
}
