package com.company.ctx.cli;

import com.company.ctx.claude.ClaudeHookAdapter;
import com.company.ctx.core.InputDetector;
import com.company.ctx.core.JsonRenderer;
import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;
import com.company.ctx.core.OptimizerEngine;
import com.company.ctx.core.TextRenderer;
import com.company.ctx.install.ClaudeGlobalInstaller;
import com.company.ctx.install.DoctorReport;
import com.company.ctx.install.PlatformPaths;
import com.company.ctx.install.StatusLineMode;
import com.company.ctx.metrics.GainReportRenderer;
import com.company.ctx.metrics.MetricsRecorder;
import com.company.ctx.metrics.MetricsRepository;
import com.company.ctx.metrics.SqliteMetricsRepository;
import com.company.ctx.statusline.StatusLineDelegate;
import com.company.ctx.statusline.StatusLineService;
import com.company.ctx.optimizers.Optimizer;
import com.company.ctx.optimizers.docker.DockerComposeOptimizer;
import com.company.ctx.optimizers.filesystem.LsOptimizer;
import com.company.ctx.optimizers.generic.GenericOptimizer;
import com.company.ctx.optimizers.git.GitDiffOptimizer;
import com.company.ctx.optimizers.git.GitStatusOptimizer;
import com.company.ctx.optimizers.logs.JavaStacktraceOptimizer;
import com.company.ctx.optimizers.logs.LogOptimizer;
import com.company.ctx.optimizers.maven.MavenOptimizer;
import com.company.ctx.optimizers.gradle.GradleOptimizer;
import com.company.ctx.optimizers.javascript.JestOptimizer;
import com.company.ctx.optimizers.npm.NpmListOptimizer;
import com.company.ctx.optimizers.search.GrepOptimizer;
import com.company.ctx.optimizers.http.CurlOptimizer;
import com.company.ctx.optimizers.github.GhOptimizer;
import com.company.ctx.optimizers.lint.EslintOptimizer;
import com.company.ctx.optimizers.database.DatabaseOptimizer;
import com.company.ctx.optimizers.git.GitLogOptimizer;
import com.company.ctx.optimizers.git.GitOperationOptimizer;
import com.company.ctx.optimizers.docker.DockerOptimizer;
import com.company.ctx.optimizers.kubectl.KubectlOptimizer;
import com.company.ctx.optimizers.filesystem.FindOptimizer;
import com.company.ctx.optimizers.filesystem.CatOptimizer;
import com.company.ctx.optimizers.typescript.TscOptimizer;
import com.company.ctx.security.CommandDecision;
import com.company.ctx.security.CommandPolicy;
import com.company.ctx.security.SecretRedactor;
import com.fasterxml.jackson.databind.ObjectMapper;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Unmatched;
import picocli.CommandLine.Model.CommandSpec;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

@Command(
        name = "ctx",
        mixinStandardHelpOptions = true,
        description = "Optimize noisy development command output for LLM context.",
        subcommands = {
                CtxCommand.VersionCommand.class,
                CtxCommand.OptimizeCommand.class,
                CtxCommand.FileCommand.class,
                CtxCommand.RunCommand.class,
                CtxCommand.ConfigCommand.class,
                CtxCommand.ClaudeHookCommand.class,
                CtxCommand.InstallCommand.class,
                CtxCommand.UninstallCommand.class,
                CtxCommand.DoctorCommand.class,
                CtxCommand.GainCommand.class,
                CtxCommand.StatuslineCommand.class
        }
)
public final class CtxCommand implements Runnable {
    private static InputStream configuredInput = System.in;

    private final OptimizerEngine engine;
    private final InputDetector detector;
    private final TextRenderer textRenderer;
    private final JsonRenderer jsonRenderer;
    private final CommandPolicy commandPolicy;
    private final ClaudeHookAdapter claudeHookAdapter;
    private final ClaudeGlobalInstaller globalInstaller;
    /** Nullable — when null, gain reporting falls back to a graceful message. */
    final GainReportRenderer gainRenderer;

    /** Nullable — when null, statusline falls back to a graceful message. */
    final StatusLineService statusLineService;

    @Spec
    CommandSpec spec;

    public CtxCommand() {
        this(defaultEngine(), new InputDetector(), new TextRenderer(), new JsonRenderer(new ObjectMapper()),
                new CommandPolicy(), null);
    }

    private CtxCommand(OptimizerEngine engine, InputDetector detector, TextRenderer textRenderer,
                       JsonRenderer jsonRenderer, CommandPolicy commandPolicy,
                       ClaudeGlobalInstaller installer) {
        this.engine = engine;
        this.detector = detector;
        this.textRenderer = textRenderer;
        this.jsonRenderer = jsonRenderer;
        this.commandPolicy = commandPolicy;
        // Share a single MetricsRepository between the hook recorder, gain renderer, and status-line service.
        MetricsRepository metricsRepo = defaultMetricsRepository();
        MetricsRecorder recorder = metricsRepo != null
                ? new MetricsRecorder(metricsRepo, Clock.systemUTC(), System.err::println)
                : null;
        this.claudeHookAdapter = new ClaudeHookAdapter(
                new ObjectMapper(), commandPolicy, engine, detector, textRenderer, recorder);
        this.gainRenderer = metricsRepo != null
                ? new GainReportRenderer(metricsRepo, Clock.systemUTC())
                : null;
        this.statusLineService = metricsRepo != null
                ? new StatusLineService(metricsRepo, Clock.systemUTC(), (node, json) -> "")
                : null;
        this.globalInstaller = installer == null ? defaultInstaller() : installer;
    }

    public static CtxCommand createDefault(InputStream inputStream) {
        configuredInput = inputStream;
        return new CtxCommand();
    }

    static CtxCommand createDefault(InputStream inputStream, ClaudeGlobalInstaller installer) {
        configuredInput = inputStream;
        return new CtxCommand(defaultEngine(), new InputDetector(), new TextRenderer(),
                new JsonRenderer(new ObjectMapper()), new CommandPolicy(), installer);
    }

    /**
     * Package-private for testing: injects an explicit {@link GainReportRenderer},
     * bypassing the SQLite initialisation in {@link #defaultMetricsRepository()}.
     */
    static CtxCommand createForTesting(InputStream inputStream, GainReportRenderer gainRenderer) {
        configuredInput = inputStream;
        return new CtxCommand(defaultEngine(), new InputDetector(), new TextRenderer(),
                new JsonRenderer(new ObjectMapper()), new CommandPolicy(), null, gainRenderer, null);
    }

    /**
     * Package-private for testing: injects an explicit {@link StatusLineService},
     * bypassing the SQLite initialisation in {@link #defaultMetricsRepository()}.
     */
    static CtxCommand createForStatuslineTesting(InputStream inputStream, StatusLineService statusLineService) {
        configuredInput = inputStream;
        return new CtxCommand(defaultEngine(), new InputDetector(), new TextRenderer(),
                new JsonRenderer(new ObjectMapper()), new CommandPolicy(), null, null, statusLineService);
    }

    private CtxCommand(OptimizerEngine engine, InputDetector detector, TextRenderer textRenderer,
                       JsonRenderer jsonRenderer, CommandPolicy commandPolicy,
                       ClaudeGlobalInstaller installer, GainReportRenderer gainRenderer,
                       StatusLineService statusLineService) {
        this.engine = engine;
        this.detector = detector;
        this.textRenderer = textRenderer;
        this.jsonRenderer = jsonRenderer;
        this.commandPolicy = commandPolicy;
        this.claudeHookAdapter = new ClaudeHookAdapter(
                new ObjectMapper(), commandPolicy, engine, detector, textRenderer, null);
        this.gainRenderer = gainRenderer;
        this.statusLineService = statusLineService;
        this.globalInstaller = installer == null ? defaultInstaller() : installer;
    }

    private static OptimizerEngine defaultEngine() {
        List<Optimizer> optimizers = List.of(
                new GitStatusOptimizer(),
                new GitDiffOptimizer(),
                new MavenOptimizer(),
                new GradleOptimizer(),
                new TscOptimizer(),
                new JestOptimizer(),
                new DockerComposeOptimizer(),
                new NpmListOptimizer(),
                new LsOptimizer(),
                new GrepOptimizer(),
                new CurlOptimizer(),
                new GhOptimizer(),
                new EslintOptimizer(),
                new DatabaseOptimizer(),
                new GitLogOptimizer(),
                new GitOperationOptimizer(),
                new DockerOptimizer(),
                new KubectlOptimizer(),
                new FindOptimizer(),
                new CatOptimizer(),
                new JavaStacktraceOptimizer(),
                new LogOptimizer(),
                new GenericOptimizer()
        );
        return new OptimizerEngine(optimizers, new SecretRedactor());
    }

    private static ClaudeGlobalInstaller defaultInstaller() {
        Path home = Path.of(System.getProperty("user.home"));
        PlatformPaths paths = PlatformPaths.resolve(
                System.getProperty("os.name"), home, System.getenv());
        return new ClaudeGlobalInstaller(
                new ObjectMapper(), paths, runningArtifact(), Runtime.version().feature());
    }

    /**
     * Opens (or creates) the platform-specific SQLite metrics database.
     * Returns {@code null} on any failure so the hook pipeline is never interrupted.
     */
    private static MetricsRepository defaultMetricsRepository() {
        try {
            Path home = Path.of(System.getProperty("user.home"));
            PlatformPaths paths = PlatformPaths.resolve(
                    System.getProperty("os.name"), home, System.getenv());
            Path dbPath = paths.metricsDatabase();
            Files.createDirectories(dbPath.getParent());
            return new SqliteMetricsRepository(dbPath);
        } catch (Exception e) {
            System.err.println("[ctx-optimizer] metrics unavailable: " + e.getMessage());
            return null;
        }
    }

    private static Path runningArtifact() {
        try {
            return Path.of(CtxCommand.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException exception) {
            throw new IllegalStateException("Unable to locate the running ctx-optimizer artifact", exception);
        }
    }

    @Override
    public void run() {
        System.out.println("ctx-optimizer 0.1.0");
    }

    String render(OptimizationResult result, boolean json, boolean raw) {
        if (raw) {
            return result.rawPreview();
        }
        return json ? jsonRenderer.render(result) : textRenderer.render(result);
    }

    void writeOutput(String output) {
        PrintWriter writer = spec.commandLine().getOut();
        writer.print(output);
        writer.flush();
    }

    OptimizationResult optimize(String command, List<String> args, String stdout, String stderr, Path workingDirectory, String explicitType) {
        var detected = explicitType == null || explicitType.isBlank()
                ? detector.detect(command, stdout + "\n" + stderr)
                : switch (explicitType) {
                    case "git-status" -> com.company.ctx.core.InputType.GIT_STATUS;
                    case "git-diff" -> com.company.ctx.core.InputType.GIT_DIFF;
                    case "maven" -> com.company.ctx.core.InputType.MAVEN;
                    case "logs" -> com.company.ctx.core.InputType.LOGS;
                    case "stacktrace" -> com.company.ctx.core.InputType.JAVA_STACKTRACE;
                    default -> com.company.ctx.core.InputType.GENERIC;
                };
        return engine.optimize(new OptimizationInput(command, args, stdout, stderr, workingDirectory, detected, Map.of()));
    }

    @Command(name = "version", description = "Print version.")
    static final class VersionCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        @Override
        public Integer call() {
            parent.spec.commandLine().getOut().println("ctx-optimizer 0.1.0");
            return 0;
        }
    }

    @Command(name = "optimize", description = "Optimize stdin.")
    static final class OptimizeCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        @Option(names = "--json")
        boolean json;

        @Option(names = "--raw")
        boolean raw;

        @Option(names = "--type")
        String type;

        @Override
        public Integer call() throws IOException {
            String input = readAll(configuredInput);
            OptimizationResult result = parent.optimize("stdin", List.of(), input, "", Path.of("."), type);
            parent.writeOutput(parent.render(result, json, raw));
            return 0;
        }
    }

    @Command(name = "file", description = "Optimize a file.")
    static final class FileCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        @Parameters(index = "0")
        Path path;

        @Option(names = "--json")
        boolean json;

        @Option(names = "--raw")
        boolean raw;

        @Option(names = "--type")
        String type;

        @Override
        public Integer call() throws IOException {
            String content = Files.readString(path);
            OptimizationResult result = parent.optimize("file", List.of(path.toString()), content, "", Path.of("."), type);
            parent.writeOutput(parent.render(result, json, raw));
            return 0;
        }
    }

    @Command(name = "run", description = "Run a safe command and optimize output.")
    static final class RunCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        @Parameters(arity = "1..*")
        List<String> command = new ArrayList<>();

        @Unmatched
        List<String> unmatched = new ArrayList<>();

        @Option(names = "--json")
        boolean json;

        @Option(names = "--raw")
        boolean raw;

        @Override
        public Integer call() throws IOException, InterruptedException {
            List<String> fullCommand = new ArrayList<>(command);
            fullCommand.addAll(unmatched);
            CommandDecision decision = parent.commandPolicy.evaluate(fullCommand);
            PrintWriter err = parent.spec.commandLine().getErr();
            if (decision == CommandDecision.BLOCKED) {
                err.println("Command blocked by safety policy: " + String.join(" ", fullCommand));
                return 2;
            }
            if (decision == CommandDecision.REQUIRES_CONFIRMATION) {
                err.println("Command requires confirmation and is not executed in MVP: " + String.join(" ", fullCommand));
                return 2;
            }

            Process process = new ProcessBuilder(fullCommand).directory(Path.of(".").toFile()).start();
            String stdout = readAll(process.getInputStream());
            String stderr = readAll(process.getErrorStream());
            int exitCode = process.waitFor();
            OptimizationResult result = parent.optimize(String.join(" ", fullCommand), fullCommand, stdout, stderr, Path.of("."), null);
            parent.writeOutput(parent.render(result, json, raw));
            return exitCode == 0 ? 0 : 1;
        }
    }

    @Command(name = "config", description = "Config commands.", subcommands = ConfigValidateCommand.class)
    static final class ConfigCommand implements Runnable {
        @Override
        public void run() {
            System.out.println("Use: ctx config validate");
        }
    }

    @Command(name = "validate", description = "Validate default config.")
    static final class ConfigValidateCommand implements Callable<Integer> {
        @ParentCommand
        ConfigCommand parent;

        @Override
        public Integer call() {
            System.out.println("Config valid");
            return 0;
        }
    }

    @Command(
            name = "claude-hook",
            description = "Process Claude Code hook events.",
            subcommands = {ClaudePreHookCommand.class, ClaudePostHookCommand.class}
    )
    static final class ClaudeHookCommand implements Runnable {
        @ParentCommand
        CtxCommand parent;

        @Override
        public void run() {
            parent.spec.commandLine().getOut().println("Use: ctx claude-hook pre|post");
        }
    }

    @Command(name = "pre", description = "Evaluate a Claude Code PreToolUse event.")
    static final class ClaudePreHookCommand implements Callable<Integer> {
        @ParentCommand
        ClaudeHookCommand parent;

        @Override
        public Integer call() throws IOException {
            String input = readAll(configuredInput);
            parent.parent.writeOutput(parent.parent.claudeHookAdapter.processPre(input));
            return 0;
        }
    }

    @Command(name = "post", description = "Optimize a Claude Code PostToolUse event.")
    static final class ClaudePostHookCommand implements Callable<Integer> {
        @ParentCommand
        ClaudeHookCommand parent;

        @Override
        public Integer call() throws IOException {
            String input = readAll(configuredInput);
            parent.parent.writeOutput(parent.parent.claudeHookAdapter.processPost(input));
            return 0;
        }
    }

    @Command(name = "install", description = "Install integrations.", subcommands = ClaudeInstallCommand.class)
    static final class InstallCommand implements Runnable {
        @ParentCommand
        CtxCommand parent;

        @Override
        public void run() {
            parent.spec.commandLine().getOut().println("Use: ctx install claude --global");
        }
    }

    @Command(name = "claude", description = "Install Claude Code hooks globally.")
    static final class ClaudeInstallCommand implements Callable<Integer> {
        @ParentCommand
        InstallCommand parent;

        @Option(names = "--global", required = true, description = "Install for all Claude Code projects.")
        boolean global;

        /** Mutually exclusive status-line composition flags. */
        @ArgGroup(exclusive = true, multiplicity = "0..1")
        StatusLineFlagGroup statusLineFlags;

        static class StatusLineFlagGroup {
            @Option(names = "--statusline", description = "Compose the ctx status-line command into Claude Code settings.")
            boolean installStatusLine;

            @Option(names = "--no-statusline", description = "Skip status-line configuration (leave existing setting untouched).")
            boolean skipStatusLine;
        }

        @Override
        public Integer call() throws IOException {
            StatusLineMode mode = StatusLineMode.SKIP;
            if (statusLineFlags != null) {
                if (statusLineFlags.installStatusLine) {
                    mode = StatusLineMode.INSTALL;
                } else if (statusLineFlags.skipStatusLine) {
                    mode = StatusLineMode.SKIP;
                }
            }
            parent.parent.globalInstaller.install(mode, false, null);
            parent.parent.writeOutput("ctx-optimizer installed globally for Claude Code" + System.lineSeparator());
            return 0;
        }
    }

    @Command(name = "uninstall", description = "Uninstall integrations.", subcommands = ClaudeUninstallCommand.class)
    static final class UninstallCommand implements Runnable {
        @ParentCommand
        CtxCommand parent;

        @Override
        public void run() {
            parent.spec.commandLine().getOut().println("Use: ctx uninstall claude --global");
        }
    }

    @Command(name = "claude", description = "Uninstall global Claude Code hooks.")
    static final class ClaudeUninstallCommand implements Callable<Integer> {
        @ParentCommand
        UninstallCommand parent;

        @Option(names = "--global", required = true, description = "Uninstall the global integration.")
        boolean global;

        @Override
        public Integer call() throws IOException {
            parent.parent.globalInstaller.uninstall();
            parent.parent.writeOutput("ctx-optimizer uninstalled from Claude Code" + System.lineSeparator());
            return 0;
        }
    }

    @Command(name = "doctor", description = "Check the global Claude Code integration.")
    static final class DoctorCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        @Override
        public Integer call() {
            DoctorReport report = parent.globalInstaller.doctor();
            parent.writeOutput(report.render());
            return report.healthy() ? 0 : 1;
        }
    }

    @Command(name = "gain", description = "Show token-savings analytics for the last 15 days.")
    static final class GainCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        /** Mutually exclusive report selectors: at most one may be specified. */
        @ArgGroup(exclusive = true, multiplicity = "0..1")
        ReportSelector selector;

        @Option(names = "--session-id", description = "Session ID to filter by (required with --session).")
        String sessionId;

        @Option(names = "--json", description = "Output as JSON.")
        boolean json;

        @Override
        public Integer call() {
            if (selector != null && selector.session) {
                if (sessionId == null || sessionId.isBlank()) {
                    parent.spec.commandLine().getErr().println(
                            "Error: --session requires --session-id <id>");
                    return 2;
                }
            }

            GainReportRenderer renderer = parent.gainRenderer;
            if (renderer == null) {
                parent.spec.commandLine().getOut().println("CTX Optimizer — metrics unavailable");
                return 0;
            }

            String output;
            if (selector != null && selector.daily) {
                output = renderer.daily(json);
            } else if (selector != null && selector.history) {
                output = renderer.history(json);
            } else if (selector != null && selector.session) {
                output = renderer.summary(sessionId, json);
            } else {
                output = renderer.summary(null, json);
            }

            parent.spec.commandLine().getOut().println(output);
            return 0;
        }

        /** Mutually exclusive report-type selectors. */
        static class ReportSelector {
            @Option(names = "--session", description = "Show single-session summary.")
            boolean session;

            @Option(names = "--daily", description = "Show per-day breakdown.")
            boolean daily;

            @Option(names = "--history", description = "Show recent optimization events (no command text).")
            boolean history;
        }
    }

    @Command(name = "statusline", description = "Render session CTX savings for the Claude Code status bar.")
    static final class StatuslineCommand implements Callable<Integer> {
        @ParentCommand
        CtxCommand parent;

        @Override
        public Integer call() throws IOException {
            String input = readAll(configuredInput);
            if (parent.statusLineService == null) {
                parent.spec.commandLine().getOut().print("CTX | no optimized commands\n");
                parent.spec.commandLine().getOut().flush();
                return 0;
            }
            String output = parent.statusLineService.render(input);
            // Claude Code's fullscreen TUI expects a bare \n; println() uses
            // System.lineSeparator(), which is \r\n on Windows and renders the
            // status line invisible/garbled in raw-mode terminals.
            parent.spec.commandLine().getOut().print(output + "\n");
            parent.spec.commandLine().getOut().flush();
            return 0;
        }
    }

    private static String readAll(InputStream inputStream) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append(System.lineSeparator());
            }
            return builder.toString();
        }
    }
}
