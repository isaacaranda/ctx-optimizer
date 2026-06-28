package com.company.ctx.optimizers.gradle;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GradleOptimizerTest {
    private final GradleOptimizer optimizer = new GradleOptimizer();

    @Test
    void supportsGradleType() {
        assertThat(optimizer.supports(input("", InputType.GRADLE))).isTrue();
        assertThat(optimizer.supports(input("", InputType.MAVEN))).isFalse();
    }

    @Test
    void failedBuildWithCompileErrors() {
        String output = """
                > Configure project :
                > Task :compileJava FAILED
                /app/src/main/java/com/example/UserService.java:42: error: cannot find symbol
                    return bar.doSomething();
                               ^
                Downloading https://services.gradle.org/distributions/gradle-8.5.zip
                > Task :processResources UP-TO-DATE

                FAILURE: Build failed with an exception.

                * What went wrong:
                > Compilation failed; see the compiler error output for details.

                BUILD FAILED in 3s
                """;
        var result = optimizer.optimize(input(output, InputType.GRADLE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("BUILD FAILED");
        assertThat(combined).contains(":compileJava FAILED");
        assertThat(combined).contains("UserService.java:42");
        assertThat(combined).doesNotContain("Downloading");
        assertThat(combined).doesNotContain("UP-TO-DATE");
    }

    @Test
    void successfulBuild() {
        String output = """
                > Task :compileJava
                > Task :processResources UP-TO-DATE
                > Task :classes
                > Task :jar
                BUILD SUCCESSFUL in 4s
                3 actionable tasks: 2 executed, 1 up-to-date
                """;
        var result = optimizer.optimize(input(output, InputType.GRADLE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("BUILD SUCCESSFUL");
        assertThat(combined).doesNotContain("UP-TO-DATE");
    }

    @Test
    void failedTestsIncluded() {
        String output = """
                > Task :test
                UserServiceTest > shouldCreateUser FAILED
                    java.lang.AssertionError at UserServiceTest.java:24
                UserServiceTest > shouldDeleteUser FAILED
                    java.lang.AssertionError at UserServiceTest.java:45
                5 tests completed, 2 failed
                > Task :test FAILED
                BUILD FAILED in 6s
                """;
        var result = optimizer.optimize(input(output, InputType.GRADLE));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("5 tests completed, 2 failed");
        assertThat(combined).contains("UserServiceTest > shouldCreateUser FAILED");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        var result = optimizer.optimize(input("", InputType.GRADLE));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(OptimizationStatus.SUCCESS);
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("./gradlew build", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
