package com.company.ctx.optimizers.git;

import com.company.ctx.core.Finding;
import com.company.ctx.core.InputType;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizationStatus;
import com.company.ctx.core.Severity;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class GitDiffOptimizer implements Optimizer {
    private static final int HUNK_BODY_LIMIT = 16;
    private static final int FILE_DETAIL_LIMIT = 80;
    private static final int GLOBAL_DETAIL_LIMIT = 320;

    private static final class FileDiff {
        private final String path;
        private final List<Hunk> hunks = new ArrayList<>();
        private int added;
        private int removed;

        private FileDiff(String path) {
            this.path = path;
        }
    }

    private static final class Hunk {
        private final String header;
        private final List<String> body = new ArrayList<>();

        private Hunk(String header) {
            this.header = header;
        }
    }

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.GIT_DIFF || input.command().startsWith("git diff");
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String diff = input.combinedOutput();
        List<FileDiff> files = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();
        FileDiff currentFile = null;
        Hunk currentHunk = null;
        int totalAdded = 0;
        int totalRemoved = 0;

        for (String line : diff.lines().toList()) {
            if (line.startsWith("diff --git ")) {
                currentFile = new FileDiff(extractPath(line));
                files.add(currentFile);
                currentHunk = null;
                continue;
            }
            if (line.startsWith("@@ ")) {
                if (currentFile == null) {
                    currentFile = new FileDiff("unknown");
                    files.add(currentFile);
                }
                currentHunk = new Hunk(line);
                currentFile.hunks.add(currentHunk);
                continue;
            }

            if (line.startsWith("+") && !line.startsWith("+++")) {
                totalAdded++;
                if (currentFile != null) {
                    currentFile.added++;
                    detectSecret(line, currentFile.path, findings);
                }
            } else if (line.startsWith("-") && !line.startsWith("---")) {
                totalRemoved++;
                if (currentFile != null) {
                    currentFile.removed++;
                }
            }

            if (currentHunk != null && !line.startsWith("\\ No newline at end of file")) {
                currentHunk.body.add(line);
            }
        }

        List<String> summary = List.of(
                "Files changed: " + files.size(),
                "Added lines: " + totalAdded,
                "Removed lines: " + totalRemoved
        );
        RenderedDetails renderedDetails = renderDetails(files);
        List<String> warnings = renderedDetails.truncated
                ? List.of("Git diff excerpts were truncated")
                : List.of();
        String optimizedContent = String.join("\n", summary) + "\n" + String.join("\n", renderedDetails.lines);

        return new OptimizationResult(
                name(),
                OptimizationStatus.SUCCESS,
                summary,
                renderedDetails.lines,
                diff,
                diff.isBlank() ? 0 : (int) diff.lines().count(),
                summary.size() + renderedDetails.lines.size(),
                diff.getBytes(StandardCharsets.UTF_8).length,
                optimizedContent.getBytes(StandardCharsets.UTF_8).length,
                findings,
                warnings,
                renderedDetails.truncated
        );
    }

    private RenderedDetails renderDetails(List<FileDiff> files) {
        List<String> details = new ArrayList<>();
        boolean truncated = false;

        for (FileDiff file : files) {
            RenderedDetails renderedFile = renderFileDetails(file);
            List<String> fileDetails = renderedFile.lines;
            truncated |= renderedFile.truncated;

            if (details.size() + fileDetails.size() > GLOBAL_DETAIL_LIMIT) {
                int available = Math.max(0, GLOBAL_DETAIL_LIMIT - details.size() - 1);
                details.addAll(fileDetails.subList(0, Math.min(available, fileDetails.size())));
                details.add("[global diff detail limit reached; remaining files or lines omitted]");
                truncated = true;
                break;
            }
            details.addAll(fileDetails);
        }

        return new RenderedDetails(List.copyOf(details), truncated);
    }

    private RenderedDetails renderFileDetails(FileDiff file) {
        List<String> lines = new ArrayList<>();
        lines.add("File: " + file.path + " +" + file.added + " -" + file.removed);
        if (isGeneratedLockfile(file.path)) {
            for (Hunk hunk : file.hunks) {
                lines.add(hunk.header);
            }
            lines.add("[generated lockfile body omitted]");
            return new RenderedDetails(List.copyOf(lines), true);
        }

        int naturalBodyLines = file.hunks.stream()
                .mapToInt(hunk -> Math.min(hunk.body.size(), HUNK_BODY_LIMIT + 1))
                .sum();
        int bodyBudget = FILE_DETAIL_LIMIT - 1 - file.hunks.size();
        boolean fileLimitReached = naturalBodyLines > bodyBudget;
        if (fileLimitReached) {
            bodyBudget--;
        }

        boolean truncated = fileLimitReached;
        int remainingHunks = file.hunks.size();
        for (Hunk hunk : file.hunks) {
            lines.add(hunk.header);
            int fairShare = remainingHunks == 0 ? 0
                    : (int) Math.ceil((double) Math.max(0, bodyBudget) / remainingHunks);
            int excerptLimit = Math.min(HUNK_BODY_LIMIT + 1, fairShare);
            List<String> excerpt = excerpt(hunk.body, excerptLimit);
            lines.addAll(excerpt);
            bodyBudget -= excerpt.size();
            remainingHunks--;
            if (excerpt.size() != hunk.body.size()) {
                truncated = true;
            }
        }
        if (fileLimitReached) {
            lines.add("[file detail limit reached; more lines omitted]");
        }
        return new RenderedDetails(List.copyOf(lines), truncated);
    }

    private List<String> excerpt(List<String> body, int limit) {
        if (body.size() <= limit) {
            return List.copyOf(body);
        }
        if (limit <= 0) {
            return List.of();
        }
        if (limit == 1) {
            return List.of("... " + body.size() + " hunk lines omitted ...");
        }
        int retainedLines = limit - 1;
        int headSize = (retainedLines + 1) / 2;
        int tailSize = retainedLines / 2;
        List<String> excerpt = new ArrayList<>(limit);
        excerpt.addAll(body.subList(0, headSize));
        excerpt.add("... " + (body.size() - retainedLines) + " hunk lines omitted ...");
        excerpt.addAll(body.subList(body.size() - tailSize, body.size()));
        return excerpt;
    }

    private String extractPath(String header) {
        String[] parts = header.split(" ");
        return parts.length >= 4 ? parts[3].replaceFirst("^b/", "") : "unknown";
    }

    private void detectSecret(String line, String file, List<Finding> findings) {
        String normalized = line.toLowerCase(Locale.ROOT);
        if (normalized.contains("password") || normalized.contains("token")) {
            findings.add(new Finding(
                    Severity.CRITICAL,
                    "SECRET_IN_DIFF",
                    "Potential secret added in diff",
                    file,
                    null,
                    line));
        }
    }

    private boolean isGeneratedLockfile(String path) {
        String name = path.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return name.equals("package-lock.json")
                || name.equals("yarn.lock")
                || name.equals("pnpm-lock.yaml")
                || name.equals("cargo.lock")
                || name.endsWith(".lock");
    }

    private record RenderedDetails(List<String> lines, boolean truncated) {
    }

    @Override
    public String name() {
        return "GitDiffOptimizer";
    }
}
