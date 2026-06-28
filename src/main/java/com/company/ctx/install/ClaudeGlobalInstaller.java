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

    public void install() throws IOException {
        if (!Files.isRegularFile(sourceJar)) {
            throw new IOException("Installer source is not a JAR file: " + sourceJar);
        }
        Files.createDirectories(paths.installDirectory());
        Files.copy(sourceJar, paths.installedJar(), StandardCopyOption.REPLACE_EXISTING);

        ObjectNode settings = readSettings();
        removeManagedHooks(settings);
        addManagedHook(settings, PRE_EVENT, "pre", 10, "Validating command with ctx-optimizer");
        addManagedHook(settings, POST_EVENT, "post", 30, "Optimizing command output");
        writeSettings(settings);
    }

    public void uninstall() throws IOException {
        if (Files.exists(paths.claudeSettings())) {
            ObjectNode settings = readSettings();
            if (removeManagedHooks(settings)) {
                writeSettings(settings);
            }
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
