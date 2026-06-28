package com.company.ctx.optimizers.logs;

import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JavaStacktraceOptimizerTest {

    @Test
    void extractsRootCauseAndApplicationFrames() {
        String stacktrace = """
                java.lang.NullPointerException: boom
                    at com.app.UserService.createUser(UserService.java:42)
                    at org.springframework.web.method.HandlerMethod.invoke(HandlerMethod.java:1)
                Caused by: java.sql.SQLException: Connection refused
                    at com.app.Database.open(Database.java:10)
                """;

        var result = new JavaStacktraceOptimizer().optimize(input(stacktrace));

        assertThat(result.summary()).contains("Top-level exception: java.lang.NullPointerException: boom",
                "Root exception: java.sql.SQLException: Connection refused");
        assertThat(result.details()).contains("com.app.UserService.createUser(UserService.java:42)");
    }

    private OptimizationInput input(String content) {
        return new OptimizationInput("cat stacktrace.log", List.of(), content, "", Path.of("."), InputType.JAVA_STACKTRACE, Map.of());
    }
}
