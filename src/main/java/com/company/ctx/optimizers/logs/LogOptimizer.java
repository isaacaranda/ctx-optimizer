package com.company.ctx.optimizers.logs;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LogOptimizer implements Optimizer {
    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.LOGS;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String logs = input.combinedOutput();
        int info = 0;
        int warn = 0;
        int error = 0;
        Map<String, Integer> messages = new LinkedHashMap<>();
        for (String line : logs.lines().toList()) {
            if (line.contains(" INFO ")) {
                info++;
            }
            if (line.contains(" WARN ")) {
                warn++;
            }
            if (line.contains(" ERROR ")) {
                error++;
            }
            String message = line.replaceFirst("^\\S+\\s+\\S+\\s+(INFO|WARN|ERROR|DEBUG|TRACE)\\s+", "");
            if (!message.equals(line)) {
                messages.merge(message, 1, Integer::sum);
            }
        }
        List<String> summary = List.of("INFO: " + info, "WARN: " + warn, "ERROR: " + error);
        List<String> details = new ArrayList<>();
        messages.forEach((message, count) -> {
            if (count > 1 || message.toUpperCase().contains("ERROR") || message.contains("Timeout")) {
                details.add(message + " x" + count);
            }
        });
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS, summary, details, logs,
                logs.isBlank() ? 0 : (int) logs.lines().count(), summary.size() + details.size(),
                logs.getBytes(StandardCharsets.UTF_8).length,
                String.join("\n", details).getBytes(StandardCharsets.UTF_8).length,
                List.<Finding>of(), List.of(), false);
    }

    @Override
    public String name() {
        return "LogOptimizer";
    }
}
