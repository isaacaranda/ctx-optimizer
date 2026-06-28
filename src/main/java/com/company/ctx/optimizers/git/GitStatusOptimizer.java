package com.company.ctx.optimizers.git;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class GitStatusOptimizer implements Optimizer {
    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GIT_STATUS || input.command().startsWith("git status");
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        List<String> lines = output.lines().toList();
        String branch = "unknown";
        String remote = "";
        List<String> modified = new ArrayList<>();
        List<String> deleted = new ArrayList<>();
        List<String> added = new ArrayList<>();
        List<String> untracked = new ArrayList<>();
        boolean inUntracked = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("On branch ")) {
                branch = trimmed.substring("On branch ".length());
            } else if (trimmed.startsWith("Your branch ")) {
                remote = trimmed;
            } else if (trimmed.startsWith("Untracked files:")) {
                inUntracked = true;
            } else if (trimmed.startsWith("modified:")) {
                modified.add(trimmed.substring("modified:".length()).trim());
                inUntracked = false;
            } else if (trimmed.startsWith("deleted:")) {
                deleted.add(trimmed.substring("deleted:".length()).trim());
                inUntracked = false;
            } else if (trimmed.startsWith("new file:")) {
                added.add(trimmed.substring("new file:".length()).trim());
                inUntracked = false;
            } else if (inUntracked && !trimmed.isBlank() && !trimmed.startsWith("(")) {
                untracked.add(trimmed);
            }
        }

        List<String> summary = new ArrayList<>();
        summary.add("Branch: " + branch);
        if (!remote.isBlank()) {
            summary.add("Remote: " + remote);
        }
        summary.add("Modified: " + modified.size());
        summary.add("Added: " + added.size());
        summary.add("Deleted: " + deleted.size());
        summary.add("Untracked: " + untracked.size());

        List<String> details = new ArrayList<>();
        modified.forEach(file -> details.add("Modified: " + file));
        added.forEach(file -> details.add("Added: " + file));
        deleted.forEach(file -> details.add("Deleted: " + file));
        untracked.forEach(file -> details.add("Untracked: " + file));

        return result(output, summary, details);
    }

    private OptimizationResult result(String raw, List<String> summary, List<String> details) {
        return new OptimizationResult(name(), OptimizationStatus.SUCCESS, summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(), summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                String.join("\n", summary) .getBytes(StandardCharsets.UTF_8).length + String.join("\n", details).getBytes(StandardCharsets.UTF_8).length,
                List.<Finding>of(), List.of(), false);
    }

    @Override
    public String name() {
        return "GitStatusOptimizer";
    }
}
