package com.company.ctx.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record OptimizationInput(
        String command,
        List<String> args,
        String stdout,
        String stderr,
        Path workingDirectory,
        InputType inputType,
        Map<String, String> metadata
) {
    public String combinedOutput() {
        String safeStdout = stdout == null ? "" : stdout;
        String safeStderr = stderr == null ? "" : stderr;
        if (safeStdout.isBlank()) {
            return safeStderr;
        }
        if (safeStderr.isBlank()) {
            return safeStdout;
        }
        return safeStdout + System.lineSeparator() + safeStderr;
    }
}
