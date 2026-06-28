package com.company.ctx.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OptimizationResultTest {

    @Test
    void calculatesReductionPercentageFromLineCounts() {
        OptimizationResult result = new OptimizationResult(
                "GenericOptimizer",
                OptimizationStatus.SUCCESS,
                List.of("summary"),
                List.of("details"),
                "raw",
                100,
                25,
                1_000,
                250,
                List.of(),
                List.of(),
                false
        );

        assertThat(result.reductionPercentage()).isEqualTo(75.0);
    }

    @Test
    void zeroOriginalLinesHasZeroReduction() {
        OptimizationResult result = new OptimizationResult(
                "GenericOptimizer",
                OptimizationStatus.SUCCESS,
                List.of(),
                List.of(),
                "",
                0,
                0,
                0,
                0,
                List.of(),
                List.of(),
                false
        );

        assertThat(result.reductionPercentage()).isZero();
    }

    @Test
    void reductionNeverBecomesNegative() {
        OptimizationResult result = new OptimizationResult(
                "GenericOptimizer",
                OptimizationStatus.SUCCESS,
                List.of(),
                List.of(),
                "",
                2,
                4,
                10,
                20,
                List.of(),
                List.of(),
                false
        );

        assertThat(result.reductionPercentage()).isZero();
    }
}
