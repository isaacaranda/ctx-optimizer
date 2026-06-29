package com.company.ctx.optimizers.docker;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DockerOptimizer implements Optimizer {

    // Failure status patterns in docker ps output
    private static final Pattern BAD_EXIT = Pattern.compile(
            "Exited \\(([1-9]\\d*)\\)|OOMKilled|Restarting",
            Pattern.CASE_INSENSITIVE);

    // Parse SIZE values for images total
    private static final Pattern SIZE_MB = Pattern.compile("(\\d+(?:\\.\\d+)?)MB");
    private static final Pattern SIZE_GB = Pattern.compile("(\\d+(?:\\.\\d+)?)GB");
    private static final Pattern SIZE_KB = Pattern.compile("(\\d+(?:\\.\\d+)?)kB", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.DOCKER;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        String cmd = input.command().toLowerCase();

        if (output.isBlank()) {
            return makeResult(input, output, List.of("[no docker output]"), List.of(), false);
        }

        if (cmd.contains("images") || cmd.contains("image ls") || cmd.contains("image list")) {
            return optimizeImages(input, output);
        }
        return optimizePs(input, output);
    }

    private OptimizationResult optimizePs(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();
        if (lines.isEmpty()) {
            return makeResult(input, output, List.of("0 containers"), List.of(), false);
        }

        // Find header line to determine column positions
        int headerIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("CONTAINER ID")) {
                headerIdx = i;
                break;
            }
        }

        List<String> details = new ArrayList<>();
        boolean failed = false;
        int total = 0;
        int running = 0;

        for (int i = (headerIdx + 1); i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isBlank()) continue;

            // Extract columns by splitting on 2+ spaces
            String[] cols = line.split("\\s{2,}");
            // docker ps columns: [0]=ID [1]=IMAGE [2]=COMMAND [3]=CREATED [4]=STATUS [5]=PORTS [6]=NAMES
            // docker ps -a may have no PORTS when exited
            if (cols.length < 5) {
                details.add(line);
                continue;
            }

            String id = cols[0].substring(0, Math.min(12, cols[0].length()));
            String image = cols[1].split("@")[0]; // strip digest
            String status = cols[4];
            String ports = cols.length >= 6 ? cols[5] : "";
            String name = cols.length >= 7 ? cols[6] : (cols.length >= 6 ? cols[5] : "");

            // If ports column looks like a name (no ->), swap
            if (!ports.contains("->") && !ports.isBlank()) {
                name = ports;
                ports = "";
            }

            // Check for failure status
            if (BAD_EXIT.matcher(status).find()) failed = true;

            // Compact status
            String compactStatus = compactStatus(status);

            // Strip IP address but keep colon+port mapping (0.0.0.0:80->80 → :80->80)
            String compactPorts = ports.replaceAll("\\d+\\.\\d+\\.\\d+\\.\\d+(?=:)", "").replace(":::", "");

            total++;
            if (status.startsWith("Up")) running++;

            String row = id + "  " + image + "  " + compactStatus;
            if (!compactPorts.isBlank()) row += "  " + compactPorts;
            row += "  " + name;
            details.add(row);
        }

        int stopped = total - running;
        String summaryText = total + " containers (" + running + " running";
        if (stopped > 0) summaryText += ", " + stopped + " stopped";
        summaryText += ")";

        return makeResult(input, output, List.of(summaryText), details, failed);
    }

    private String compactStatus(String status) {
        if (status.startsWith("Up ")) return status; // already compact
        if (status.startsWith("Exited")) return "Exited";
        if (status.startsWith("Restarting")) return "Restarting";
        if (status.startsWith("Created")) return "Created";
        if (status.startsWith("Paused")) return "Paused";
        return status;
    }

    private OptimizationResult optimizeImages(OptimizationInput input, String output) {
        List<String> lines = output.lines().toList();
        List<String> details = new ArrayList<>();
        double totalMB = 0;
        int count = 0;

        for (String line : lines) {
            if (line.startsWith("REPOSITORY") || line.isBlank()) continue;

            String[] cols = line.strip().split("\\s{2,}");
            // columns: [0]=REPOSITORY [1]=TAG [2]=IMAGE ID [3]=CREATED [4]=SIZE
            if (cols.length < 5) {
                details.add(line.strip());
                continue;
            }

            String repo = cols[0];
            String tag = cols[1];
            String size = cols[4];

            String name = "<none>".equals(tag) ? repo : repo + ":" + tag;
            details.add(name + "  " + size);
            count++;

            // Accumulate total size
            Matcher gbM = SIZE_GB.matcher(size);
            if (gbM.find()) {
                totalMB += Double.parseDouble(gbM.group(1)) * 1024;
            } else {
                Matcher mbM = SIZE_MB.matcher(size);
                if (mbM.find()) {
                    totalMB += Double.parseDouble(mbM.group(1));
                } else {
                    Matcher kbM = SIZE_KB.matcher(size);
                    if (kbM.find()) totalMB += Double.parseDouble(kbM.group(1)) / 1024;
                }
            }
        }

        String sizeStr;
        if (totalMB >= 1024) {
            sizeStr = String.format("%.1f GB", totalMB / 1024);
        } else {
            sizeStr = String.format("%.0f MB", totalMB);
        }
        List<String> summary = List.of(count + " images, " + sizeStr + " total");
        return makeResult(input, output, summary, details, false);
    }

    private OptimizationResult makeResult(OptimizationInput input, String raw,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, raw,
                raw.isBlank() ? 0 : (int) raw.lines().count(),
                summary.size() + details.size(),
                raw.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "DockerOptimizer"; }
}
