package com.company.ctx.install;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformPathsTest {

    @Test
    void resolvesWindowsLocalAppData() {
        PlatformPaths paths = PlatformPaths.resolve(
                "Windows 11", Path.of("C:/Users/test"), Map.of("LOCALAPPDATA", "C:/Users/test/AppData/Local"));

        assertThat(paths.installDirectory()).isEqualTo(Path.of("C:/Users/test/AppData/Local/ctx-optimizer"));
        assertThat(paths.installedJar()).isEqualTo(paths.installDirectory().resolve("ctx-optimizer.jar"));
        assertThat(paths.claudeSettings()).isEqualTo(Path.of("C:/Users/test/.claude/settings.json"));
    }

    @Test
    void resolvesLinuxXdgDataHome() {
        PlatformPaths paths = PlatformPaths.resolve(
                "Linux", Path.of("/home/test"), Map.of("XDG_DATA_HOME", "/data/test"));

        assertThat(paths.installDirectory()).isEqualTo(Path.of("/data/test/ctx-optimizer"));
    }

    @Test
    void fallsBackToLinuxLocalShare() {
        PlatformPaths paths = PlatformPaths.resolve("Linux", Path.of("/home/test"), Map.of());

        assertThat(paths.installDirectory()).isEqualTo(Path.of("/home/test/.local/share/ctx-optimizer"));
    }

    @Test
    void resolvesMacApplicationSupport() {
        PlatformPaths paths = PlatformPaths.resolve("Mac OS X", Path.of("/Users/test"), Map.of());

        assertThat(paths.installDirectory())
                .isEqualTo(Path.of("/Users/test/Library/Application Support/ctx-optimizer"));
    }
}
