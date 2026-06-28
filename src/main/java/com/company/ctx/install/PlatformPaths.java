package com.company.ctx.install;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

public record PlatformPaths(Path installDirectory, Path installedJar, Path claudeSettings) {

    public static PlatformPaths resolve(String osName, Path home, Map<String, String> environment) {
        String normalizedOs = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        Path dataRoot;
        if (normalizedOs.contains("win")) {
            dataRoot = environmentPath(environment, "LOCALAPPDATA",
                    home.resolve("AppData").resolve("Local"));
        } else if (normalizedOs.contains("mac")) {
            dataRoot = home.resolve("Library").resolve("Application Support");
        } else {
            dataRoot = environmentPath(environment, "XDG_DATA_HOME",
                    home.resolve(".local").resolve("share"));
        }

        Path installDirectory = dataRoot.resolve("ctx-optimizer");
        return new PlatformPaths(
                installDirectory,
                installDirectory.resolve("ctx-optimizer.jar"),
                home.resolve(".claude").resolve("settings.json"));
    }

    public Path metricsDatabase() {
        return installDirectory().resolve("metrics.db");
    }

    private static Path environmentPath(Map<String, String> environment, String name, Path fallback) {
        String value = environment.get(name);
        return value == null || value.isBlank() ? fallback : Path.of(value);
    }
}
