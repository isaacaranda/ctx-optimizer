package com.company.ctx.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RendererTest {

    @Test
    void textRendererIncludesStandardRawHint() {
        OptimizationResult result = sampleResult();

        String rendered = new TextRenderer().render(result);

        assertThat(rendered).contains("[GenericOptimizer]");
        assertThat(rendered).contains("Raw:");
        assertThat(rendered).contains("Use --raw to view full output");
        assertThat(rendered).contains("Reduction: 50.00%");
        assertThat(rendered).contains("Optimized content lines: 5");
        assertThat(rendered).doesNotContain("Optimized lines:");
    }

    @Test
    void jsonRendererEmitsParseableJson() throws Exception {
        OptimizationResult result = sampleResult();

        String rendered = new JsonRenderer(new ObjectMapper()).render(result);

        assertThat(new ObjectMapper().readTree(rendered).get("optimizer").asText())
                .isEqualTo("GenericOptimizer");
    }

    private OptimizationResult sampleResult() {
        return new OptimizationResult(
                "GenericOptimizer",
                OptimizationStatus.SUCCESS,
                List.of("Summary line"),
                List.of("Detail line"),
                "Raw line",
                10,
                5,
                100,
                50,
                List.of(new Finding(Severity.WARNING, "TYPE", "message", "file.txt", 1, "evidence")),
                List.of("warning"),
                false
        );
    }
}
