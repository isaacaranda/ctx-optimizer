package com.company.ctx.optimizers.git;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.Severity;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitDiffOptimizerTest {

    @Test
    void summarizesFilesAndDetectsSecrets() {
        String diff = """
                diff --git a/app.properties b/app.properties
                --- a/app.properties
                +++ b/app.properties
                @@ -1,2 +1,3 @@
                -logging.level.root=INFO
                +logging.level.root=DEBUG
                +spring.datasource.password=secret
                diff --git a/UserService.java b/UserService.java
                --- a/UserService.java
                +++ b/UserService.java
                @@ -10,6 +10,7 @@ public User createUser(Request request) {
                + validate(request);
                """;

        var result = new GitDiffOptimizer().optimize(input(diff));

        assertThat(result.summary()).contains("Files changed: 2", "Added lines: 3", "Removed lines: 1");
        assertThat(result.details()).contains(
                "File: app.properties +2 -1",
                "@@ -1,2 +1,3 @@",
                "-logging.level.root=INFO",
                "+logging.level.root=DEBUG",
                "+spring.datasource.password=secret",
                "File: UserService.java +1 -0",
                "@@ -10,6 +10,7 @@ public User createUser(Request request) {",
                "+ validate(request);");
        assertThat(result.findings()).anySatisfy(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
            assertThat(finding.type()).isEqualTo("SECRET_IN_DIFF");
        });
    }

    @Test
    void keepsHeadAndTailOfLargeHunksWithExplicitOmission() {
        StringBuilder diff = new StringBuilder("""
                diff --git a/Feature.java b/Feature.java
                --- a/Feature.java
                +++ b/Feature.java
                @@ -1,0 +1,20 @@
                """);
        for (int index = 1; index <= 20; index++) {
            diff.append("+line ").append(index).append('\n');
        }

        var result = new GitDiffOptimizer().optimize(input(diff.toString()));

        assertThat(result.details()).contains("+line 1", "+line 8", "... 4 hunk lines omitted ...", "+line 13", "+line 20");
        assertThat(result.details()).doesNotContain("+line 9", "+line 12");
        assertThat(result.truncated()).isTrue();
        assertThat(result.warnings()).contains("Git diff excerpts were truncated");
    }

    @Test
    void omitsGeneratedLockfileBodiesButKeepsHunkHeaders() {
        String diff = """
                diff --git a/package-lock.json b/package-lock.json
                --- a/package-lock.json
                +++ b/package-lock.json
                @@ -10,2 +10,3 @@
                -  "version": "1.0.0",
                +  "version": "1.1.0",
                +  "integrity": "sha512-noise",
                """;

        var result = new GitDiffOptimizer().optimize(input(diff));

        assertThat(result.details()).contains(
                "File: package-lock.json +2 -1",
                "@@ -10,2 +10,3 @@",
                "[generated lockfile body omitted]");
        assertThat(result.details()).noneMatch(line -> line.contains("sha512-noise"));
        assertThat(result.truncated()).isTrue();
    }

    @Test
    void capsDetailsPerFile() {
        StringBuilder diff = new StringBuilder("""
                diff --git a/Large.java b/Large.java
                --- a/Large.java
                +++ b/Large.java
                """);
        for (int hunk = 0; hunk < 10; hunk++) {
            diff.append("@@ -1,0 +1,20 @@ section").append(hunk).append('\n');
            for (int line = 0; line < 20; line++) {
                diff.append("+h").append(hunk).append(" line ").append(line).append('\n');
            }
        }

        var result = new GitDiffOptimizer().optimize(input(diff.toString()));

        assertThat(result.details()).hasSizeLessThanOrEqualTo(80);
        assertThat(result.details()).anyMatch(line -> line.contains("file detail limit reached"));
        assertThat(result.details()).contains("@@ -1,0 +1,20 @@ section9");
        assertThat(result.truncated()).isTrue();
    }

    private OptimizationInput input(String content) {
        return new OptimizationInput("git diff", List.of(), content, "", Path.of("."), InputType.GIT_DIFF, Map.of());
    }
}
