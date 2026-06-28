package com.company.ctx.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;

public final class JsonRenderer {
    private final ObjectMapper objectMapper;

    public JsonRenderer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String render(OptimizationResult result) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of(
                    "optimizer", result.optimizerName(),
                    "status", result.status(),
                    "summary", result.summary(),
                    "details", result.details(),
                    "findings", result.findings(),
                    "warnings", result.warnings(),
                    "stats", Map.of(
                            "originalLines", result.originalLines(),
                            "optimizedLines", result.optimizedLines(),
                            "originalBytes", result.originalBytes(),
                            "optimizedBytes", result.optimizedBytes(),
                            "reductionPercentage", result.reductionPercentage()
                    )
            ));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not render JSON", e);
        }
    }
}
