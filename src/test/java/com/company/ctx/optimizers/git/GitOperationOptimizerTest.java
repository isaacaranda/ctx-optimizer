package com.company.ctx.optimizers.git;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitOperationOptimizerTest {
    private final GitOperationOptimizer optimizer = new GitOperationOptimizer();

    @Test
    void supportsGitOperationType() {
        assertThat(optimizer.supports(input("git commit -m \"msg\"", ""))).isTrue();
        assertThat(optimizer.supports(input("git log", "", InputType.GIT_LOG))).isFalse();
    }

    @Test
    void commitSuccessCondensedToOneLine() {
        String output = """
                [main abc1234] feat: add GitLogOptimizer
                 2 files changed, 45 insertions(+), 3 deletions(-)
                 create mode 100644 src/main/java/com/company/ctx/optimizers/git/GitLogOptimizer.java
                """;

        var result = optimizer.optimize(input("git commit -m \"feat: add GitLogOptimizer\"", output));

        String combined = combined(result);
        assertThat(combined).contains("ok commit");
        assertThat(combined).contains("abc1234");
        assertThat(combined).contains("feat: add GitLogOptimizer");
    }

    @Test
    void pushSuccessCondensedToOneLine() {
        String output = """
                Enumerating objects: 5, done.
                Counting objects: 100% (5/5), done.
                Delta compression using up to 8 threads
                Compressing objects: 100% (3/3), done.
                Writing objects: 100% (3/3), 1.23 KiB | 1.23 MiB/s, done.
                Total 3 (delta 2), reused 0 (delta 0), pack-reused 0
                remote: Resolving deltas: 100% (2/2), completed with 2 local objects.
                To github.com:company/repo.git
                   abc1234..def5678  main -> main
                """;

        var result = optimizer.optimize(input("git push origin main", output));

        String combined = combined(result);
        assertThat(combined).contains("ok push");
        assertThat(combined).contains("main");
    }

    @Test
    void conflictOutputDetectedAsFailed() {
        String output = """
                Auto-merging src/main/java/App.java
                CONFLICT (content): Merge conflict in src/main/java/App.java
                Automatic merge failed; fix conflicts and then commit the result.
                """;

        var result = optimizer.optimize(input("git pull origin main", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("CONFLICT");
    }

    @Test
    void errorOutputDetectedAsFailed() {
        String output = """
                error: failed to push some refs to 'github.com:company/repo.git'
                hint: Updates were rejected because the remote contains work that you do
                hint: not have locally.
                """;

        var result = optimizer.optimize(input("git push origin main", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
    }

    @Test
    void nothingToCommitPassesThroughAsIs() {
        String output = "On branch main\nnothing to commit, working tree clean\n";

        var result = optimizer.optimize(input("git commit", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("nothing to commit");
    }

    @Test
    void alreadyUpToDatePassesThroughAsIs() {
        String output = "Already up to date.\n";

        var result = optimizer.optimize(input("git pull", output));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        assertThat(combined(result)).contains("Already up to date");
    }

    @Test
    void pullWithNCommitsCondensed() {
        String output = """
                remote: Enumerating objects: 10, done.
                remote: Counting objects: 100% (10/10), done.
                Updating abc1234..def5678
                Fast-forward
                 src/main/java/App.java | 5 +++++
                 README.md             | 2 +-
                 2 files changed, 6 insertions(+), 1 deletion(-)
                """;

        var result = optimizer.optimize(input("git pull origin main", output));

        String combined = combined(result);
        assertThat(combined).contains("ok pull");
    }

    @Test
    void checkoutBranchCondensed() {
        String output = "Switched to branch 'feature/new-optimizer'\n";

        var result = optimizer.optimize(input("git checkout feature/new-optimizer", output));

        String combined = combined(result);
        assertThat(combined).contains("ok checkout");
        assertThat(combined).contains("feature/new-optimizer");
    }

    @Test
    void largeVerbosePushCompressesSignificantly() {
        // Typical push output: 20+ lines of progress → 1 ok line
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 15; i++) sb.append("remote: Resolving deltas: ").append(i * 6).append("% done\n");
        sb.append("To github.com:company/repo.git\n");
        sb.append("   abc1234..def5678  main -> main\n");
        int inputLines = (int) sb.toString().lines().count();

        var result = optimizer.optimize(input("git push origin main", sb.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // 17 lines → 1-2 output lines: at least 5x compression
        assertThat(outputLines).isLessThan(inputLines / 5);
        assertThat(combined(result)).contains("ok push");
    }

    @Test
    void emptyInputDoesNotThrow() {
        assertThat(optimizer.optimize(input("git push", ""))).isNotNull();
    }

    private OptimizationInput input(String command, String content) {
        return input(command, content, InputType.GIT_OPERATION);
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
