package com.company.ctx.core;

import com.company.ctx.optimizers.Optimizer;
import com.company.ctx.security.SecretRedactor;

import java.nio.file.Path;
import java.util.List;

public final class OptimizerEngine {
    private final List<Optimizer> optimizers;
    private final SecretRedactor secretRedactor;

    public OptimizerEngine(List<Optimizer> optimizers, SecretRedactor secretRedactor) {
        this.optimizers = List.copyOf(optimizers);
        this.secretRedactor = secretRedactor;
    }

    public OptimizationResult optimize(OptimizationInput input) {
        OptimizationInput safeInput = new OptimizationInput(
                input.command(),
                input.args(),
                secretRedactor.redact(input.stdout()),
                secretRedactor.redact(input.stderr()),
                input.workingDirectory() == null ? Path.of(".") : input.workingDirectory(),
                input.inputType(),
                input.metadata()
        );

        Optimizer optimizer = optimizers.stream()
                .filter(candidate -> candidate.supports(safeInput))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No optimizer available"));
        OptimizationResult result = optimizer.optimize(safeInput);
        return new OptimizationResult(
                result.optimizerName(),
                result.status(),
                result.summary().stream().map(secretRedactor::redact).toList(),
                result.details().stream().map(secretRedactor::redact).toList(),
                secretRedactor.redact(result.rawPreview()),
                result.originalLines(),
                result.optimizedLines(),
                result.originalBytes(),
                result.optimizedBytes(),
                result.findings(),
                result.warnings().stream().map(secretRedactor::redact).toList(),
                result.truncated()
        );
    }
}
