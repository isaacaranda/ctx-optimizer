package com.company.ctx.optimizers.git;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitStatusOptimizerTest {

    @Test
    void summarizesBranchAndChangedFiles() {
        String status = """
                On branch develop
                Your branch is ahead of 'origin/develop' by 1 commit.

                Changes not staged for commit:
                  modified:   src/main/java/UserService.java
                  deleted:    old.txt

                Untracked files:
                  notes.md
                """;

        var result = new GitStatusOptimizer().optimize(input(status));

        assertThat(result.summary()).contains("Branch: develop", "Modified: 1", "Deleted: 1", "Untracked: 1");
        assertThat(result.details()).contains("Modified: src/main/java/UserService.java", "Untracked: notes.md");
    }

    private OptimizationInput input(String content) {
        return new OptimizationInput("git status", List.of(), content, "", Path.of("."), InputType.GIT_STATUS, Map.of());
    }
}
