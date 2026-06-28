package com.company.ctx.claude;

import com.company.ctx.core.InputDetector;
import com.company.ctx.core.OptimizerEngine;
import com.company.ctx.core.TextRenderer;
import com.company.ctx.metrics.DailyGain;
import com.company.ctx.metrics.GainSummary;
import com.company.ctx.metrics.MetricsRecorder;
import com.company.ctx.metrics.MetricsRepository;
import com.company.ctx.metrics.OptimizationMetric;
import com.company.ctx.optimizers.Optimizer;
import com.company.ctx.optimizers.generic.GenericOptimizer;
import com.company.ctx.optimizers.git.GitStatusOptimizer;
import com.company.ctx.security.CommandPolicy;
import com.company.ctx.security.SecretRedactor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClaudeHookAdapterTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private ClaudeHookAdapter adapter;
    private OptimizerEngine engine;

    @BeforeEach
    void setUp() {
        List<Optimizer> optimizers = List.of(new GitStatusOptimizer(), new GenericOptimizer());
        engine = new OptimizerEngine(optimizers, new SecretRedactor());
        adapter = new ClaudeHookAdapter(mapper, new CommandPolicy(), engine, new InputDetector(), new TextRenderer(), null);
    }

    @Test
    void preAllowsKnownSafeCommandWithoutOverridingClaudePermissions() throws Exception {
        JsonNode output = mapper.readTree(adapter.processPre(preEvent("git status")));

        assertThat(output.isEmpty()).isTrue();
    }

    @Test
    void preDeniesBlockedCommand() throws Exception {
        JsonNode output = mapper.readTree(adapter.processPre(preEvent("rm -rf target")));

        assertThat(output.at("/hookSpecificOutput/permissionDecision").asText()).isEqualTo("deny");
        assertThat(output.at("/hookSpecificOutput/permissionDecisionReason").asText()).contains("blocked");
    }

    @Test
    void preDeniesDestructiveCommandInCompoundShellExpression() throws Exception {
        JsonNode output = mapper.readTree(adapter.processPre(preEvent("git status && rm -rf target")));

        assertThat(output.at("/hookSpecificOutput/permissionDecision").asText()).isEqualTo("deny");
    }

    @Test
    void preAsksForUnknownCommand() throws Exception {
        JsonNode output = mapper.readTree(adapter.processPre(preEvent("npm publish")));

        assertThat(output.at("/hookSpecificOutput/permissionDecision").asText()).isEqualTo("ask");
    }

    @Test
    void postReplacesBashOutputWithOptimizedRedactedOutput() throws Exception {
        var event = mapper.createObjectNode();
        event.put("hook_event_name", "PostToolUse");
        event.put("tool_name", "Bash");
        event.put("cwd", ".");
        event.putObject("tool_input").put("command", "echo diagnostics");
        event.putObject("tool_response")
                .put("stdout", "On branch main\nAPI_KEY=super-secret\nnothing to commit, working tree clean\n")
                .put("stderr", "")
                .put("interrupted", false)
                .put("isImage", false);

        JsonNode output = mapper.readTree(adapter.processPost(mapper.writeValueAsString(event)));
        JsonNode replacement = output.at("/hookSpecificOutput/updatedToolOutput");

        assertThat(replacement.path("stdout").asText()).contains("GenericOptimizer");
        assertThat(replacement.path("stdout").asText()).contains("[REDACTED]");
        assertThat(replacement.path("stdout").asText()).doesNotContain("super-secret");
        assertThat(replacement.path("stderr").asText()).isEmpty();
        assertThat(replacement.path("interrupted").asBoolean()).isFalse();
        assertThat(replacement.path("isImage").asBoolean()).isFalse();
    }

    @Test
    void ignoresEventsForToolsOtherThanBash() throws Exception {
        String input = "{\"hook_event_name\":\"PostToolUse\",\"tool_name\":\"Write\"}";

        assertThat(mapper.readTree(adapter.processPost(input)).isEmpty()).isTrue();
    }

    @Test
    void rejectsMalformedJson() {
        assertThatThrownBy(() -> adapter.processPre("not-json"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid Claude hook JSON");
    }

    @Test
    void postReturnsValidOutputEvenWhenMetricsRepositoryThrows() throws Exception {
        MetricsRepository failingRepo = new MetricsRepository() {
            @Override
            public void record(OptimizationMetric metric) {
                throw new RuntimeException("DB is down");
            }

            @Override
            public GainSummary summary(Instant since, String sessionId) {
                return new GainSummary(0, 0, 0, 0);
            }

            @Override
            public List<DailyGain> daily(Instant since) {
                return List.of();
            }

            @Override
            public List<OptimizationMetric> recent(Instant since, int limit) {
                return List.of();
            }

            @Override
            public void purgeOlderThan(Instant cutoff) {
            }
        };
        MetricsRecorder recorder = new MetricsRecorder(failingRepo, Clock.systemUTC(), s -> {});
        ClaudeHookAdapter adapterWithRecorder = new ClaudeHookAdapter(
                mapper, new CommandPolicy(), engine, new InputDetector(), new TextRenderer(), recorder);

        var event = mapper.createObjectNode();
        event.put("hook_event_name", "PostToolUse");
        event.put("tool_name", "Bash");
        event.put("cwd", ".");
        event.put("session_id", "test-session");
        event.putObject("tool_input").put("command", "git status");
        event.putObject("tool_response")
                .put("stdout", "On branch main\nnothing to commit\n")
                .put("stderr", "")
                .put("interrupted", false)
                .put("isImage", false);

        JsonNode output = mapper.readTree(adapterWithRecorder.processPost(mapper.writeValueAsString(event)));
        JsonNode replacement = output.at("/hookSpecificOutput/updatedToolOutput");

        // Valid output must still be returned despite the recorder throwing
        assertThat(replacement.path("stdout").asText()).isNotEmpty();
        assertThat(replacement.path("stderr").asText()).isEmpty();
    }

    private String preEvent(String command) {
        return """
                {
                  "hook_event_name": "PreToolUse",
                  "tool_name": "Bash",
                  "tool_input": {"command": %s}
                }
                """.formatted(toJson(command));
    }

    private String toJson(String value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }
}
