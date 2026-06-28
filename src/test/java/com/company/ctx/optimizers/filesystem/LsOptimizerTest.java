package com.company.ctx.optimizers.filesystem;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class LsOptimizerTest {
    private final LsOptimizer optimizer = new LsOptimizer();

    @Test
    void supportsLsType() {
        assertThat(optimizer.supports(input("", InputType.LS))).isTrue();
        assertThat(optimizer.supports(input("", InputType.GREP))).isFalse();
    }

    @Test
    void shortOutputPassesThroughUnchanged() {
        String output = "file1.java\nfile2.java\nfile3.java\n";
        var result = optimizer.optimize(input(output, InputType.LS));

        assertThat(result.optimizedLines()).isEqualTo(result.originalLines());
    }

    @Test
    void longFormatRemovesPermissionsOwnerGroup() {
        String output = """
                total 48
                drwxr-xr-x  8 isaac staff  256 Jan 15 10:30 src
                -rw-r--r--  1 isaac staff  892 Jan 15 10:25 pom.xml
                -rw-r--r--  1 isaac staff 2048 Jan 15 10:20 README.md
                -rw-r--r--  1 isaac staff  128 Jan 14 09:00 .gitignore
                drwxr-xr-x  3 isaac staff   96 Jan 13 14:00 target
                -rw-r--r--  1 isaac staff  512 Jan 12 08:00 config.yaml
                -rw-r--r--  1 isaac staff  256 Jan 11 07:00 build.gradle
                -rw-r--r--  1 isaac staff  111 Jan 10 06:00 settings.gradle
                drwxr-xr-x  2 isaac staff   64 Jan 09 05:00 docs
                -rw-r--r--  1 isaac staff  444 Jan 08 04:00 docker-compose.yml
                -rw-r--r--  1 isaac staff  333 Jan 07 03:00 Dockerfile
                -rw-r--r--  1 isaac staff  222 Jan 06 02:00 .env.example
                -rw-r--r--  1 isaac staff  111 Jan 05 01:00 .editorconfig
                -rw-r--r--  1 isaac staff  100 Jan 04 00:00 .eslintrc.js
                -rw-r--r--  1 isaac staff   99 Jan 03 23:00 .prettierrc
                -rw-r--r--  1 isaac staff   88 Jan 02 22:00 tsconfig.json
                -rw-r--r--  1 isaac staff   77 Jan 01 21:00 package.json
                -rw-r--r--  1 isaac staff   66 Dec 31 20:00 package-lock.json
                -rw-r--r--  1 isaac staff   55 Dec 30 19:00 jest.config.js
                -rw-r--r--  1 isaac staff   44 Dec 29 18:00 babel.config.js
                -rw-r--r--  1 isaac staff   33 Dec 28 17:00 webpack.config.js
                """;
        var result = optimizer.optimize(input(output, InputType.LS));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("pom.xml");
        assertThat(combined).contains("src");
        assertThat(combined).doesNotContain("drwxr-xr-x");
        assertThat(combined).doesNotContain("isaac");
        assertThat(combined).doesNotContain("staff");
        assertThat(combined).doesNotContain("total 48");
        // Summary counts dirs and files
        assertThat(combined).contains("dir");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.LS))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("ls -la", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
