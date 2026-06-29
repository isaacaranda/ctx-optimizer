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

    @Test
    void deepStackCompressesSignificantlyWhilePreservingAppFramesAndRootCause() {
        // Exception + 3 app frames + 40 Spring/Hibernate framework frames
        // + Caused by + 1 app frame + 15 framework frames = ~62 input lines
        StringBuilder st = new StringBuilder();
        st.append("java.lang.IllegalStateException: Order processing failed\n");
        st.append("\tat com.company.app.OrderService.process(OrderService.java:88)\n");
        st.append("\tat com.company.app.PaymentService.charge(PaymentService.java:34)\n");
        st.append("\tat com.company.app.CheckoutController.checkout(CheckoutController.java:55)\n");
        for (int i = 1; i <= 40; i++) {
            st.append("\tat org.springframework.web.servlet.FrameworkServlet.processRequest(FrameworkServlet.java:")
              .append(900 + i).append(")\n");
        }
        st.append("Caused by: java.sql.SQLException: Deadlock detected\n");
        st.append("\tat com.company.app.OrderRepository.save(OrderRepository.java:12)\n");
        for (int i = 1; i <= 15; i++) {
            st.append("\tat org.hibernate.internal.SessionImpl.doFlush(SessionImpl.java:").append(1000 + i).append(")\n");
        }

        int inputLines = (int) st.toString().lines().count();
        var result = new JavaStacktraceOptimizer().optimize(input(st.toString()));
        int outputLines = result.summary().size() + result.details().size();

        // ~62 input lines → ~5 output lines: at least 8x compression
        assertThat(outputLines).isLessThan(inputLines / 8);

        // Root cause and app frames preserved
        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("IllegalStateException: Order processing failed");
        assertThat(combined).contains("SQLException: Deadlock detected");
        assertThat(combined).contains("OrderService");
        assertThat(combined).contains("PaymentService");

        // Framework noise absent
        assertThat(combined).doesNotContain("FrameworkServlet");
        assertThat(combined).doesNotContain("SessionImpl");
    }

    private OptimizationInput input(String content) {
        return new OptimizationInput("cat stacktrace.log", List.of(), content, "", Path.of("."), InputType.JAVA_STACKTRACE, Map.of());
    }
}
