package com.company.ctx.optimizers.search;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GrepOptimizerTest {
    private final GrepOptimizer optimizer = new GrepOptimizer();

    @Test
    void supportsGrepType() {
        assertThat(optimizer.supports(input("", InputType.GREP))).isTrue();
        assertThat(optimizer.supports(input("", InputType.LS))).isFalse();
    }

    @Test
    void matchLinesKeptWithSummary() {
        String output = """
                src/api/client.ts:8:import { ApiResponse } from './types';
                src/utils/format.ts:3:export function format(value: any): string {
                """;
        var result = optimizer.optimize(input(output, InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).contains("src/api/client.ts:8");
        assertThat(combined).contains("src/utils/format.ts:3");
        assertThat(combined).contains("2 match");
    }

    @Test
    void noMatchesReturnsMessage() {
        var result = optimizer.optimize(input("", InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).containsIgnoringCase("no matches");
    }

    @Test
    void ansiCodesStripped() {
        String output = "[35msrc/Foo.ts[0m:[32m10[0m:const x = 1;\n";
        var result = optimizer.optimize(input(output, InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("[35m").doesNotContain("[0m").doesNotContain("[32m");
        assertThat(combined).contains("src/Foo.ts");
    }

    @Test
    void separatorLinesRemoved() {
        String output = """
                src/Foo.ts:1:first match
                --
                src/Bar.ts:5:second match
                --
                """;
        var result = optimizer.optimize(input(output, InputType.GREP));

        String combined = String.join("\n", result.summary()) + "\n" + String.join("\n", result.details());
        assertThat(combined).doesNotContain("--");
        assertThat(combined).contains("src/Foo.ts:1");
        assertThat(combined).contains("src/Bar.ts:5");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("", InputType.GREP))).isNotNull();
    }

    private OptimizationInput input(String content, InputType type) {
        return new OptimizationInput("rg \"import\"", List.of(), content, "", Path.of("."), type, Map.of());
    }
}
