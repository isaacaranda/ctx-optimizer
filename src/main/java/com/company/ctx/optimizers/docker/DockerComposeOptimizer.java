package com.company.ctx.optimizers.docker;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class DockerComposeOptimizer implements Optimizer {

    private static final Pattern ANSI      = Pattern.compile("\\x1B\\[[;\\d]*m");
    private static final Pattern ERROR_WARN = Pattern.compile("(?i)\\b(error|warn|warning|exception|fatal)\\b");
    private static final Pattern STARTUP   = Pattern.compile(
            "(?i)(started on port|tomcat started|listening on|server started|ready to accept|" +
            "application started|started in \\d|running on port)");
    private static final Pattern EXIT      = Pattern.compile("(?i)(exited with code|container.*exit)");

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.DOCKER_COMPOSE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return empty(input);
        }

        List<String> kept = new ArrayList<>();

        for (String line : output.lines().toList()) {
            String clean = ANSI.matcher(line).replaceAll("").strip();
            if (clean.isBlank()) continue;

            // "[+] Running N/N" and "✔ Container ... Started"
            if (clean.startsWith("[+] Running") || clean.matches("[✔✓] Container .+")) {
                kept.add(clean); continue;
            }
            if (ERROR_WARN.matcher(clean).find()) { kept.add(clean); continue; }
            if (STARTUP.matcher(clean).find())    { kept.add(clean); continue; }
            if (EXIT.matcher(clean).find())       { kept.add(clean); continue; }
        }

        if (kept.isEmpty()) kept.add("All services started successfully");

        boolean hasError = kept.stream().anyMatch(l -> l.toLowerCase().contains("error"));
        String rendered = String.join("\n", kept);
        return new OptimizationResult(name(),
                hasError ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                List.of("Docker: " + kept.size() + " relevant line(s)"), kept, output,
                (int) output.lines().count(), kept.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    private OptimizationResult empty(OptimizationInput input) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS,
                List.of("No docker output"), List.of(), "", 0, 0, 0, 0, List.of(), List.of(), false);
    }

    @Override
    public String name() { return "DockerComposeOptimizer"; }
}
