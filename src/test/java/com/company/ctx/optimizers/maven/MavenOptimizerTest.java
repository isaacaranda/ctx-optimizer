package com.company.ctx.optimizers.maven;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MavenOptimizerTest {

    @Test
    void summarizesFailedBuildAndTests() {
        String output = """
                [INFO] -------------------------------------------------------
                [ERROR] COMPILATION ERROR :
                [ERROR] /app/src/main/java/UserService.java:[42,13] cannot find symbol
                [ERROR] Tests run: 12, Failures: 2, Errors: 1, Skipped: 0
                [ERROR]   UserServiceTest.shouldCreateUser:52 expected ACTIVE
                [INFO] BUILD FAILURE
                """;

        var result = new MavenOptimizer().optimize(input(output));

        assertThat(result.summary()).contains("Status: FAILED", "Tests run: 12", "Failures: 2", "Errors: 1");
        assertThat(result.details()).anySatisfy(line -> assertThat(line).contains("UserService.java"));
        assertThat(result.details()).anySatisfy(line -> assertThat(line).contains("UserServiceTest.shouldCreateUser"));
    }

    private OptimizationInput input(String content) {
        return new OptimizationInput("mvn test", List.of(), content, "", Path.of("."), InputType.MAVEN, Map.of());
    }
}
