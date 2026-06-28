package com.company.ctx.claude;

import com.company.ctx.core.InputDetector;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizerEngine;
import com.company.ctx.core.TextRenderer;
import com.company.ctx.metrics.MetricsRecorder;
import com.company.ctx.security.CommandDecision;
import com.company.ctx.security.CommandPolicy;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class ClaudeHookAdapter {
    private final ObjectMapper mapper;
    private final CommandPolicy commandPolicy;
    private final OptimizerEngine engine;
    private final InputDetector detector;
    private final TextRenderer renderer;
    /** Nullable — when null, metrics recording is skipped silently. */
    private final MetricsRecorder recorder;

    public ClaudeHookAdapter(ObjectMapper mapper, CommandPolicy commandPolicy, OptimizerEngine engine,
                             InputDetector detector, TextRenderer renderer, MetricsRecorder recorder) {
        this.mapper = mapper;
        this.commandPolicy = commandPolicy;
        this.engine = engine;
        this.detector = detector;
        this.renderer = renderer;
        this.recorder = recorder;
    }

    public String processPre(String json) {
        JsonNode event = parse(json);
        if (!"Bash".equals(event.path("tool_name").asText())) {
            return write(mapper.createObjectNode());
        }

        String command = event.at("/tool_input/command").asText("");
        CommandDecision decision = commandPolicy.evaluate(tokenize(command));
        if (decision == CommandDecision.ALLOWED) {
            return write(mapper.createObjectNode());
        }

        String permissionDecision = decision == CommandDecision.BLOCKED ? "deny" : "ask";
        String reason = decision == CommandDecision.BLOCKED
                ? "Command blocked by ctx-optimizer safety policy"
                : "Command requires user confirmation by ctx-optimizer safety policy";
        ObjectNode hookOutput = mapper.createObjectNode();
        hookOutput.put("hookEventName", "PreToolUse");
        hookOutput.put("permissionDecision", permissionDecision);
        hookOutput.put("permissionDecisionReason", reason);
        ObjectNode output = mapper.createObjectNode();
        output.set("hookSpecificOutput", hookOutput);
        return write(output);
    }

    public String processPost(String json) {
        JsonNode event = parse(json);
        if (!"Bash".equals(event.path("tool_name").asText())) {
            return write(mapper.createObjectNode());
        }

        String sessionId = event.path("session_id").asText("");
        String command = event.at("/tool_input/command").asText("");
        String stdout = event.at("/tool_response/stdout").asText("");
        String stderr = event.at("/tool_response/stderr").asText("");
        Path cwd = safePath(event.path("cwd").asText("."));
        var inputType = detector.detect(command, stdout + "\n" + stderr);
        var result = engine.optimize(new OptimizationInput(
                command, tokenize(command), stdout, stderr, cwd, inputType, Map.of("source", "claude-code")));

        String rendered = renderer.render(result);
        ObjectNode replacement = mapper.createObjectNode();
        replacement.put("stdout", rendered);
        replacement.put("stderr", "");
        replacement.put("interrupted", event.at("/tool_response/interrupted").asBoolean(false));
        replacement.put("isImage", event.at("/tool_response/isImage").asBoolean(false));

        ObjectNode hookOutput = mapper.createObjectNode();
        hookOutput.put("hookEventName", "PostToolUse");
        hookOutput.set("updatedToolOutput", replacement);
        ObjectNode output = mapper.createObjectNode();
        output.set("hookSpecificOutput", hookOutput);
        String responseJson = write(output);
        try {
            if (recorder != null) {
                recorder.record(sessionId, result, stdout + stderr, rendered);
            }
        } catch (Exception e) {
            System.err.println("[ctx-optimizer] metrics error: " + e.getMessage());
        }
        return responseJson;
    }

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid Claude hook JSON", exception);
        }
    }

    private String write(JsonNode output) {
        try {
            return mapper.writeValueAsString(output);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to write Claude hook JSON", exception);
        }
    }

    private List<String> tokenize(String command) {
        if (command == null || command.isBlank()) {
            return List.of();
        }
        return Arrays.stream(command.trim().split("\\s+"))
                .filter(token -> !token.isBlank())
                .toList();
    }

    private Path safePath(String value) {
        try {
            return Path.of(value);
        } catch (InvalidPathException exception) {
            return Path.of(".");
        }
    }
}
